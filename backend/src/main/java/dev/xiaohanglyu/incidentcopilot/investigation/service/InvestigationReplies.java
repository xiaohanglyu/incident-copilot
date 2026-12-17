package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.time.Duration;
import java.util.UUID;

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

/**
 * What happens to a reply after its message pair is committed: the model is called with
 * no transaction open, and the outcome is committed before anything is returned.
 *
 * <p>A reply ends exactly once. A late write, such as a model answer that arrives after the
 * reply was expired, changes nothing. A failed reply never reverses the start of the
 * investigation, and no prompt is ever retried.
 */
@Service
class InvestigationReplies {

    private static final Logger log = LoggerFactory.getLogger(InvestigationReplies.class);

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
            logRecorded(admitted, MessageStatus.FAILED, startedAt);
            throw failure;
        }

        MessageStatus status = transactionTemplate.execute(transaction -> recordReply(admitted, text));
        logRecorded(admitted, status, startedAt);

        if (status == MessageStatus.INTERRUPTED) {
            throw InvestigationErrors.replyInterrupted();
        }
        if (status == MessageStatus.FAILED) {
            // The deadline passed and the reply was expired before this answer arrived.
            throw ModelErrors.timeout();
        }
        return messageRepository.find(admitted.replyId()).orElseThrow();
    }

    /** Fails the session's pending reply if it outlived the model deadline. */
    void expireAbandonedReplies(UUID sessionId) {
        int expired = messageRepository.expireAbandonedReplies(sessionId, deadline);
        if (expired > 0) {
            log.info("Abandoned investigation replies expired: sessionId={} count={}", sessionId, expired);
        }
    }

    /** Rechecks, with the incident locked, that the sender may still send before saving the text. */
    private MessageStatus recordReply(AdmittedMessage admitted, String text) {
        IncidentRecord incident = incidentRepository.lockForUpdate(admitted.projectId(), admitted.incidentId())
                .orElseThrow();
        ProjectAccess access = incidentAccess.load(admitted.call().userId(), admitted.projectId());

        if (incident.status() != IncidentStatus.INVESTIGATING
                || !incidentAccess.canContinueInvestigation(access, incident)) {
            return messageRepository.finishReply(admitted.replyId(), MessageStatus.INTERRUPTED, "")
                    ? MessageStatus.INTERRUPTED : MessageStatus.FAILED;
        }
        return messageRepository.finishReply(admitted.replyId(), MessageStatus.COMPLETE, text)
                ? MessageStatus.COMPLETE : MessageStatus.FAILED;
    }

    private static void logRecorded(AdmittedMessage admitted, MessageStatus status, long startedAt) {
        log.info("Investigation reply recorded: sessionId={} messageId={} status={} durationMs={}",
                admitted.sessionId(), admitted.replyId(), status,
                Duration.ofNanos(System.nanoTime() - startedAt).toMillis());
    }
}
