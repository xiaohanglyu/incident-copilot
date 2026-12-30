package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.agent.domain.AgentTurn;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.exception.IncidentErrors;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationMessage;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationSession;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.FirstMessageRequest;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.FollowUpMessageRequest;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationMessageView;
import dev.xiaohanglyu.incidentcopilot.investigation.exception.InvestigationErrors;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationMessageRepository;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationSessionRepository;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelCallability;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logStartAndCompletion;

/**
 * Investigation chat (spec 009): the messages of a session, and sends, the first of
 * which creates the incident's default session.
 *
 * <p>Access is read again on every request and derived from the incident: there is no
 * session state machine. Reads never create a session.
 *
 * <p>A send is admitted in one transaction that holds the incident's lock: it rechecks
 * access, status, version, and the model, and commits any start of investigation, the new
 * default session, and the message pair together. A rejected send changes nothing. The
 * agent loop starts only after that commit, by {@link InvestigationReplies}.
 */
@Service
public class InvestigationChat {

    private static final Logger log = LoggerFactory.getLogger(InvestigationChat.class);

    private final InvestigationAccess investigationAccess;
    private final IncidentRepository incidentRepository;
    private final IncidentManagement incidentManagement;
    private final InvestigationSessionRepository sessionRepository;
    private final InvestigationMessageRepository messageRepository;
    private final InvestigationReplies investigationReplies;
    private final InvestigationContext investigationContext;
    private final ModelRegistry modelRegistry;
    private final ModelCallability modelCallability;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    InvestigationChat(InvestigationAccess investigationAccess, IncidentRepository incidentRepository,
            IncidentManagement incidentManagement, InvestigationSessionRepository sessionRepository,
            InvestigationMessageRepository messageRepository, InvestigationReplies investigationReplies,
            InvestigationContext investigationContext, ModelRegistry modelRegistry,
            ModelCallability modelCallability, TransactionTemplate transactionTemplate, Clock clock) {
        this.investigationAccess = investigationAccess;
        this.incidentRepository = incidentRepository;
        this.incidentManagement = incidentManagement;
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.investigationReplies = investigationReplies;
        this.investigationContext = investigationContext;
        this.modelRegistry = modelRegistry;
        this.modelCallability = modelCallability;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    /**
     * A page of the session's messages, newest first. An abandoned pending reply is expired first.
     */
    public PageResponse<InvestigationMessageView> listMessages(UUID actorId, UUID projectId, UUID incidentId,
            UUID sessionId, PageQuery page) {
        investigationAccess.requireReadable(actorId, projectId, incidentId);
        InvestigationSession session = sessionRepository.find(incidentId, sessionId)
                .orElseThrow(InvestigationErrors::sessionNotFound);

        investigationReplies.expireAbandonedReplies(session.id());
        PageResponse<InvestigationMessage> messages = messageRepository.listPage(session.id(), page);
        return new PageResponse<>(messages.content().stream().map(InvestigationMessageView::from).toList(),
                messages.page(), messages.size(), messages.totalElements(), messages.totalPages());
    }

    /**
     * Creates the default session with the chosen model and sends its first message. From
     * OPEN this also starts the investigation, as the sender.
     */
    public InvestigationMessageView sendFirstMessage(UUID actorId, UUID projectId, UUID incidentId, JsonNode body) {
        AgentTurn turn = admitFirstMessage(actorId, projectId, incidentId, body);
        return InvestigationMessageView.from(investigationReplies.replyTo(turn));
    }

    /**
     * As {@link #sendFirstMessage}, but the reply arrives as text pieces. The message is
     * admitted before this returns, so a rejected Send fails here, before any stream.
     */
    public Flux<String> streamFirstMessage(UUID actorId, UUID projectId, UUID incidentId, JsonNode body) {
        return investigationReplies.streamReply(admitFirstMessage(actorId, projectId, incidentId, body));
    }

    /**
     * Sends a message in an existing session, with the session's own model.
     */
    public InvestigationMessageView sendMessage(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId,
            JsonNode body) {
        AgentTurn turn = admitMessage(actorId, projectId, incidentId, sessionId, body);
        return InvestigationMessageView.from(investigationReplies.replyTo(turn));
    }

    /**
     * As {@link #sendMessage}, but the reply arrives as text pieces after the message is admitted.
     */
    public Flux<String> streamMessage(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId,
            JsonNode body) {
        return investigationReplies.streamReply(admitMessage(actorId, projectId, incidentId, sessionId, body));
    }

    private AgentTurn admitFirstMessage(UUID actorId, UUID projectId, UUID incidentId, JsonNode body) {
        FirstMessageRequest request = FirstMessageRequest.from(body);

        return transactionTemplate.execute(transaction -> {
            logStartAndCompletion(log, "Investigation message acceptance", "actorId={} projectId={} incidentId={}",
                    actorId, projectId, incidentId);

            IncidentRecord incident = investigationAccess.lockForNewSession(actorId, projectId, incidentId);
            requireActiveInvestigation(incident);

            if (incident.version() != request.incidentVersion()) {
                throw IncidentErrors.staleVersion();
            }

            if (sessionRepository.findDefault(incidentId).isPresent()) {
                throw InvestigationErrors.defaultSessionExists();
            }
            ModelDefinition model = modelRegistry.findModel(request.modelId())
                    .orElseThrow(ModelErrors::modelNotFound);
            modelCallability.requireCallable(model);

            if (incident.status() == IncidentStatus.OPEN) {
                incidentManagement.startInvestigationByFirstMessage(actorId, incident);
                // The model sees the incident as this Send left it: under investigation.
                incident = incidentRepository.find(projectId, incidentId).orElseThrow();
            }
            UUID sessionId = sessionRepository.insert(incidentId, true, InvestigationSessionRepository.DEFAULT_TITLE,
                    model.id(), actorId);
            logAfterCommit(() -> log.info(
                    "Investigation session created: sessionId={} incidentId={} userId={} modelId={}", sessionId,
                    incidentId, actorId, model.id()));

            return admit(actorId, incident, sessionId, model, request.prompt());
        });
    }

    private AgentTurn admitMessage(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId,
            JsonNode body) {
        FollowUpMessageRequest request = FollowUpMessageRequest.from(body);

        return transactionTemplate.execute(transaction -> {
            logStartAndCompletion(log, "Investigation message acceptance",
                    "actorId={} projectId={} incidentId={} sessionId={}", actorId, projectId, incidentId, sessionId);

            IncidentRecord incident = investigationAccess.lockForExistingSession(actorId, projectId, incidentId);
            InvestigationSession session = sessionRepository.find(incidentId, sessionId)
                    .orElseThrow(InvestigationErrors::sessionNotFound);
            investigationAccess.requireInvestigating(incident);

            if (session.version() != request.version()) {
                throw InvestigationErrors.sessionVersionConflict();
            }
            ModelDefinition model = modelRegistry.findModel(session.modelId())
                    .orElseThrow(ModelErrors::modelUnavailable);
            modelCallability.requireCallable(model);

            if (!sessionRepository.recordMessageAdmitted(session.id(), session.version())) {
                throw InvestigationErrors.sessionVersionConflict();
            }
            return admit(actorId, incident, session.id(), model, request.prompt());
        });
    }

    // Commits the message pair and builds the call from the incident as it stands and the
    // turns completed before it.
    private AgentTurn admit(UUID actorId, IncidentRecord incident, UUID sessionId, ModelDefinition model,
            String prompt) {
        Instant admittedAt = clock.instant();
        investigationReplies.expireAbandonedReplies(sessionId);

        if (messageRepository.hasPendingReply(sessionId)) {
            throw InvestigationErrors.replyPending();
        }

        List<InvestigationMessage> history = messageRepository.listAll(sessionId);
        UUID replyId = messageRepository.insertPair(sessionId, prompt, model.id());
        logAfterCommit(() -> log.info("Investigation message accepted: sessionId={} messageId={} userId={}",
                sessionId, replyId, actorId));

        ModelCall call = investigationContext.buildCall(model, incident, history, prompt, actorId);
        return new AgentTurn(UUID.fromString(RequestId.current()), replyId,
                new InvestigationScope(incident.projectId(), incident.id(), sessionId), call, admittedAt);
    }

    private static void requireActiveInvestigation(IncidentRecord incident) {
        if (!incident.status().canAcceptInvestigationMessages()) {
            throw InvestigationErrors.investigationNotActive();
        }
    }
}
