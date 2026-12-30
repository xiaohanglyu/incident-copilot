package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import dev.xiaohanglyu.incidentcopilot.agent.config.AgentLoopProperties;
import dev.xiaohanglyu.incidentcopilot.agent.domain.AgentTurn;
import dev.xiaohanglyu.incidentcopilot.agent.service.AgentLoop;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationMessage;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageStatus;
import dev.xiaohanglyu.incidentcopilot.investigation.exception.InvestigationErrors;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationMessageRepository;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * What happens to a reply after its message pair is committed: the agent loop runs with
 * no transaction open, and the outcome is committed before anything is returned.
 *
 * <p>A streamed reply is saved as it arrives: each batch of text is checkpointed, and
 * only then sent on, so what a reader saw is never more than what was saved. Stop or a
 * disconnect ends it INTERRUPTED and a provider failure or timeout FAILED, both keeping the
 * text saved so far.
 *
 * <p>A reply ends exactly once. A late write, such as a model answer that arrives after the
 * reply was expired, changes nothing. A failed reply never reverses the start of the
 * investigation, and no prompt is ever retried.
 */
@Service
class InvestigationReplies {

    private static final Logger log = LoggerFactory.getLogger(InvestigationReplies.class);

    /** How often a streamed reply's text is saved and sent on. */
    static final Duration CHECKPOINT_INTERVAL = Duration.ofMillis(250);
    private static final int CHECKPOINT_MAX_PIECES = 256;

    private final AgentLoop agentLoop;
    private final InvestigationMessageRepository messageRepository;
    private final IncidentRepository incidentRepository;
    private final IncidentAccess incidentAccess;
    private final TransactionTemplate transactionTemplate;
    private final Duration deadline;

    InvestigationReplies(AgentLoop agentLoop, InvestigationMessageRepository messageRepository,
            IncidentRepository incidentRepository, IncidentAccess incidentAccess,
            TransactionTemplate transactionTemplate, AgentLoopProperties limits) {
        this.agentLoop = agentLoop;
        this.messageRepository = messageRepository;
        this.incidentRepository = incidentRepository;
        this.incidentAccess = incidentAccess;
        this.transactionTemplate = transactionTemplate;
        this.deadline = limits.timeout();
    }

    /**
     * Runs the agent loop and commits its answer. Throws the loop's error after saving the
     * reply as FAILED, or {@code REPLY_INTERRUPTED} after saving it as INTERRUPTED when the
     * sender may no longer send or the investigation has ended.
     */
    InvestigationMessage replyTo(AgentTurn turn) {
        long startedAt = System.nanoTime();

        String text;
        try {
            text = agentLoop.streamAnswer(turn, () -> isStillAllowedToSend(turn))
                    .collect(Collectors.joining())
                    .block();
        } catch (RuntimeException failure) {
            MessageStatus failedStatus = statusAfter(failure);
            messageRepository.finishReply(turn.replyId(), failedStatus, "");
            logRecorded(turn, failedStatus, Mode.COMPLETE, startedAt);
            throw failure;
        }

        MessageStatus status = transactionTemplate.execute(transaction -> recordReply(turn, text, ""));
        logRecorded(turn, status, Mode.COMPLETE, startedAt);

        if (status == MessageStatus.INTERRUPTED) {
            throw InvestigationErrors.replyInterrupted();
        }
        if (status == MessageStatus.FAILED) {
            // The deadline passed and the reply was expired before this answer arrived.
            throw ModelErrors.timeout();
        }
        return messageRepository.find(turn.replyId()).orElseThrow();
    }

    /**
     * Streams the reply. Every batch is checkpointed before it is sent on, after checking
     * that the sender may still send. The stream ends with the reply committed COMPLETE,
     * or fails with the agent loop's error, {@code REPLY_INTERRUPTED}, or {@code MODEL_TIMEOUT}
     * when the reply was expired meanwhile. Cancelling it, as Stop or a disconnect does,
     * stops the work under way and ends the reply INTERRUPTED.
     */
    Flux<String> streamReply(AgentTurn turn) {
        return Flux.defer(() -> {
            long startedAt = System.nanoTime();
            AtomicReference<String> saved = new AtomicReference<>("");

            return agentLoop.streamAnswer(turn, () -> isStillAllowedToSend(turn))
                    .bufferTimeout(CHECKPOINT_MAX_PIECES, CHECKPOINT_INTERVAL)
                    .publishOn(Schedulers.boundedElastic())
                    .concatMapIterable(pieces -> checkpoint(turn, saved, pieces, startedAt))
                    .concatWith(Mono.fromRunnable(() -> recordStreamedReply(turn, saved.get(), startedAt)))
                    .doOnError(failure -> endStream(turn, statusAfter(failure), saved.get(), startedAt))
                    .doOnCancel(() -> endStream(turn, MessageStatus.INTERRUPTED, saved.get(), startedAt));
        });
    }

    /** Saves the text so far, then lets this batch through. */
    private List<String> checkpoint(AgentTurn turn, AtomicReference<String> saved, List<String> pieces,
            long startedAt) {
        String text = saved.get() + String.join("", pieces);

        if (!isStillAllowedToSend(turn)) {
            endStream(turn, MessageStatus.INTERRUPTED, saved.get(), startedAt);
            throw InvestigationErrors.replyInterrupted();
        }
        if (!messageRepository.checkpointReply(turn.replyId(), text)) {
            // The reply was expired while the model was still answering.
            throw ModelErrors.timeout();
        }

        saved.set(text);
        log.debug("Investigation reply checkpointed: messageId={} length={}", turn.replyId(), text.length());
        return pieces;
    }

    /** Commits the whole reply, which must happen before {@code done} is sent. */
    private void recordStreamedReply(AgentTurn turn, String text, long startedAt) {
        MessageStatus status = transactionTemplate.execute(transaction -> recordReply(turn, text, text));
        logRecorded(turn, status, Mode.STREAM, startedAt);

        if (status == MessageStatus.INTERRUPTED) {
            throw InvestigationErrors.replyInterrupted();
        }
        if (status == MessageStatus.FAILED) {
            throw ModelErrors.timeout();
        }
    }

    /**
     * Ends a still pending streamed reply, keeping its saved text. Does nothing once it
     * has ended, so the first outcome wins.
     */
    private void endStream(AgentTurn turn, MessageStatus status, String text, long startedAt) {
        if (messageRepository.finishReply(turn.replyId(), status, text)) {
            logRecorded(turn, status, Mode.STREAM, startedAt);
        }
    }

    /** How a reply ends when the agent loop fails. */
    private static MessageStatus statusAfter(Throwable failure) {
        return InvestigationErrors.isReplyInterrupted(failure) ? MessageStatus.INTERRUPTED : MessageStatus.FAILED;
    }

    /** Whether the incident is still under investigation and the sender may still send in it. */
    private boolean isStillAllowedToSend(AgentTurn turn) {
        IncidentRecord incident = incidentRepository.find(turn.scope().projectId(), turn.scope().incidentId())
                .orElse(null);
        if (incident == null || incident.status() != IncidentStatus.INVESTIGATING) {
            return false;
        }
        ProjectAccess access = incidentAccess.load(turn.modelCall().userId(), turn.scope().projectId());
        return incidentAccess.canContinueInvestigation(access, incident);
    }

    /** Fails the session's pending reply if it outlived the overall deadline. */
    void expireAbandonedReplies(UUID sessionId) {
        int expired = messageRepository.expireAbandonedReplies(sessionId, deadline);
        if (expired > 0) {
            log.info("Abandoned investigation replies expired: sessionId={} count={}", sessionId, expired);
        }
    }

    /**
     * Rechecks, with the incident locked, that the sender may still send before saving the
     * text.
     *
     * @param interruptedText what to keep if the sender may no longer send: nothing for a
     *        whole reply nobody has seen, the text already shown for a stream
     */
    private MessageStatus recordReply(AgentTurn turn, String text, String interruptedText) {
        IncidentRecord incident = incidentRepository.lockForUpdate(turn.scope().projectId(), turn.scope().incidentId())
                .orElseThrow();
        ProjectAccess access = incidentAccess.load(turn.modelCall().userId(), turn.scope().projectId());

        if (incident.status() != IncidentStatus.INVESTIGATING
                || !incidentAccess.canContinueInvestigation(access, incident)) {
            return messageRepository.finishReply(turn.replyId(), MessageStatus.INTERRUPTED, interruptedText)
                    ? MessageStatus.INTERRUPTED : MessageStatus.FAILED;
        }
        return messageRepository.finishReply(turn.replyId(), MessageStatus.COMPLETE, text)
                ? MessageStatus.COMPLETE : MessageStatus.FAILED;
    }

    private static void logRecorded(AgentTurn turn, MessageStatus status, Mode mode, long startedAt) {
        log.info("Investigation reply recorded: sessionId={} messageId={} status={} mode={} durationMs={}",
                turn.scope().sessionId(), turn.replyId(), status, mode,
                Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
    }

    /** How the reply was delivered. */
    private enum Mode {
        COMPLETE,
        STREAM
    }
}
