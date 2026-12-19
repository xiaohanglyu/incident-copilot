package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationMessage;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageStatus;
import dev.xiaohanglyu.incidentcopilot.investigation.exception.InvestigationErrors;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationMessageRepository;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelInvoker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * What happens to a reply after its message pair is committed: the model is called with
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

    private final ModelInvoker modelInvoker;
    private final InvestigationMessageRepository messageRepository;
    private final IncidentRepository incidentRepository;
    private final IncidentAccess incidentAccess;
    private final TransactionTemplate transactionTemplate;
    private final Duration deadline;

    InvestigationReplies(ModelInvoker modelInvoker, InvestigationMessageRepository messageRepository,
            IncidentRepository incidentRepository, IncidentAccess incidentAccess,
            TransactionTemplate transactionTemplate, ModelInvocationProperties invocation) {
        this.modelInvoker = modelInvoker;
        this.messageRepository = messageRepository;
        this.incidentRepository = incidentRepository;
        this.incidentAccess = incidentAccess;
        this.transactionTemplate = transactionTemplate;
        this.deadline = invocation.timeout();
    }

    /**
     * Calls the model and commits its reply. Throws the model's error after saving the
     * reply as FAILED, or {@code REPLY_INTERRUPTED} after saving it as INTERRUPTED when the
     * sender may no longer send or the investigation has ended.
     */
    InvestigationMessage replyTo(AdmittedMessage admitted) {
        long startedAt = System.nanoTime();

        String text;
        try {
            text = modelInvoker.complete(admitted.call());
        } catch (ApiException failure) {
            messageRepository.finishReply(admitted.replyId(), MessageStatus.FAILED, "");
            logRecorded(admitted, MessageStatus.FAILED, Mode.COMPLETE, startedAt);
            throw failure;
        }

        MessageStatus status = transactionTemplate.execute(transaction -> recordReply(admitted, text, ""));
        logRecorded(admitted, status, Mode.COMPLETE, startedAt);

        if (status == MessageStatus.INTERRUPTED) {
            throw InvestigationErrors.replyInterrupted();
        }
        if (status == MessageStatus.FAILED) {
            // The deadline passed and the reply was expired before this answer arrived.
            throw ModelErrors.timeout();
        }
        return messageRepository.find(admitted.replyId()).orElseThrow();
    }

    /**
     * Streams the reply. Every batch is checkpointed before it is sent on, after checking
     * that the sender may still send. The stream ends with the reply committed COMPLETE,
     * or fails with the model's error, {@code REPLY_INTERRUPTED}, or {@code MODEL_TIMEOUT}
     * when the reply was expired meanwhile. Cancelling it, as Stop or a disconnect does,
     * closes the provider connection and ends the reply INTERRUPTED.
     */
    Flux<String> streamReply(AdmittedMessage admitted) {
        return Flux.defer(() -> {
            long startedAt = System.nanoTime();
            AtomicReference<String> saved = new AtomicReference<>("");

            return modelInvoker.stream(admitted.call())
                    .bufferTimeout(CHECKPOINT_MAX_PIECES, CHECKPOINT_INTERVAL)
                    .publishOn(Schedulers.boundedElastic())
                    .concatMapIterable(pieces -> checkpoint(admitted, saved, pieces, startedAt))
                    .concatWith(Mono.fromRunnable(() -> recordStreamedReply(admitted, saved.get(), startedAt)))
                    .doOnError(failure -> endStream(admitted, MessageStatus.FAILED, saved.get(), startedAt))
                    .doOnCancel(() -> endStream(admitted, MessageStatus.INTERRUPTED, saved.get(), startedAt));
        });
    }

    /** Saves the text so far, then lets this batch through. */
    private List<String> checkpoint(AdmittedMessage admitted, AtomicReference<String> saved, List<String> pieces,
            long startedAt) {
        String text = saved.get() + String.join("", pieces);

        if (!isStillAllowedToSend(admitted)) {
            endStream(admitted, MessageStatus.INTERRUPTED, saved.get(), startedAt);
            throw InvestigationErrors.replyInterrupted();
        }
        if (!messageRepository.checkpointReply(admitted.replyId(), text)) {
            // The reply was expired while the model was still answering.
            throw ModelErrors.timeout();
        }

        saved.set(text);
        log.debug("Investigation reply checkpointed: messageId={} length={}", admitted.replyId(), text.length());
        return pieces;
    }

    /** Commits the whole reply, which must happen before {@code done} is sent. */
    private void recordStreamedReply(AdmittedMessage admitted, String text, long startedAt) {
        MessageStatus status = transactionTemplate.execute(transaction -> recordReply(admitted, text, text));
        logRecorded(admitted, status, Mode.STREAM, startedAt);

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
    private void endStream(AdmittedMessage admitted, MessageStatus status, String text, long startedAt) {
        if (messageRepository.finishReply(admitted.replyId(), status, text)) {
            logRecorded(admitted, status, Mode.STREAM, startedAt);
        }
    }

    /** Whether the incident is still under investigation and the sender may still send in it. */
    private boolean isStillAllowedToSend(AdmittedMessage admitted) {
        IncidentRecord incident = incidentRepository.find(admitted.projectId(), admitted.incidentId()).orElse(null);
        if (incident == null || incident.status() != IncidentStatus.INVESTIGATING) {
            return false;
        }
        ProjectAccess access = incidentAccess.load(admitted.call().userId(), admitted.projectId());
        return incidentAccess.canContinueInvestigation(access, incident);
    }

    /** Fails the session's pending reply if it outlived the model deadline. */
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
    private MessageStatus recordReply(AdmittedMessage admitted, String text, String interruptedText) {
        IncidentRecord incident = incidentRepository.lockForUpdate(admitted.projectId(), admitted.incidentId())
                .orElseThrow();
        ProjectAccess access = incidentAccess.load(admitted.call().userId(), admitted.projectId());

        if (incident.status() != IncidentStatus.INVESTIGATING
                || !incidentAccess.canContinueInvestigation(access, incident)) {
            return messageRepository.finishReply(admitted.replyId(), MessageStatus.INTERRUPTED, interruptedText)
                    ? MessageStatus.INTERRUPTED : MessageStatus.FAILED;
        }
        return messageRepository.finishReply(admitted.replyId(), MessageStatus.COMPLETE, text)
                ? MessageStatus.COMPLETE : MessageStatus.FAILED;
    }

    private static void logRecorded(AdmittedMessage admitted, MessageStatus status, Mode mode, long startedAt) {
        log.info("Investigation reply recorded: sessionId={} messageId={} status={} mode={} durationMs={}",
                admitted.sessionId(), admitted.replyId(), status, mode,
                Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
    }

    /** How the reply was delivered. */
    private enum Mode {
        COMPLETE,
        STREAM
    }
}
