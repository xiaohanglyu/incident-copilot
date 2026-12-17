package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.exception.IncidentErrors;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.Visibility;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationMessage;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationSession;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageRole;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageStatus;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.FirstMessageRequest;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.FollowUpMessageRequest;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationMessageView;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationSessionView;
import dev.xiaohanglyu.incidentcopilot.investigation.exception.InvestigationErrors;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationMessageRepository;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationSessionRepository;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConversationTurn;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConversationTurn.TurnRole;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelInvoker;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;

/**
 * Investigation chat (spec 009): the incident's default session, its messages, and sends.
 *
 * <p>Access is read again on every request and derived from the incident: there is no
 * session state machine. Reads never create a session.
 *
 * <p>A send is admitted in one transaction that holds the incident's lock: it rechecks
 * access, status, version, and the model, and commits any start of investigation, the new
 * default session, and the message pair together. A rejected send changes nothing. The
 * model is called only after that commit, by {@link InvestigationReplies}.
 */
@Service
public class InvestigationChat {

    private static final Logger log = LoggerFactory.getLogger(InvestigationChat.class);

    private final IncidentAccess incidentAccess;
    private final IncidentRepository incidentRepository;
    private final IncidentManagement incidentManagement;
    private final InvestigationSessionRepository sessionRepository;
    private final InvestigationMessageRepository messageRepository;
    private final InvestigationReplies investigationReplies;
    private final ModelRegistry modelRegistry;
    private final ModelInvoker modelInvoker;
    private final TransactionTemplate transactionTemplate;

    InvestigationChat(IncidentAccess incidentAccess, IncidentRepository incidentRepository,
            IncidentManagement incidentManagement, InvestigationSessionRepository sessionRepository,
            InvestigationMessageRepository messageRepository, InvestigationReplies investigationReplies,
            ModelRegistry modelRegistry, ModelInvoker modelInvoker, TransactionTemplate transactionTemplate) {
        this.incidentAccess = incidentAccess;
        this.incidentRepository = incidentRepository;
        this.incidentManagement = incidentManagement;
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.investigationReplies = investigationReplies;
        this.modelRegistry = modelRegistry;
        this.modelInvoker = modelInvoker;
        this.transactionTemplate = transactionTemplate;
    }

    /** The incident's default session, or empty when nobody has sent a message yet. */
    public Optional<InvestigationSessionView> getDefaultSession(UUID actorId, UUID projectId, UUID incidentId) {
        readableIncident(actorId, projectId, incidentId);

        return sessionRepository.findDefault(incidentId).map(this::viewOf);
    }

    /** A page of the session's messages, newest first. An abandoned pending reply is expired first. */
    public PageResponse<InvestigationMessageView> listMessages(UUID actorId, UUID projectId, UUID incidentId,
            UUID sessionId, Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of());
        readableIncident(actorId, projectId, incidentId);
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
        AdmittedMessage admitted = admitFirstMessage(actorId, projectId, incidentId, body);
        return InvestigationMessageView.from(investigationReplies.replyTo(admitted));
    }

    /**
     * As {@link #sendFirstMessage}, but the reply arrives as text pieces. The message is
     * admitted before this returns, so a rejected Send fails here, before any stream.
     */
    public Flux<String> streamFirstMessage(UUID actorId, UUID projectId, UUID incidentId, JsonNode body) {
        return investigationReplies.streamReply(admitFirstMessage(actorId, projectId, incidentId, body));
    }

    /** Sends a message in an existing session, with the session's own model. */
    public InvestigationMessageView sendMessage(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId,
            JsonNode body) {
        AdmittedMessage admitted = admitMessage(actorId, projectId, incidentId, sessionId, body);
        return InvestigationMessageView.from(investigationReplies.replyTo(admitted));
    }

    /** As {@link #sendMessage}, but the reply arrives as text pieces after the message is admitted. */
    public Flux<String> streamMessage(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId,
            JsonNode body) {
        return investigationReplies.streamReply(admitMessage(actorId, projectId, incidentId, sessionId, body));
    }

    private AdmittedMessage admitFirstMessage(UUID actorId, UUID projectId, UUID incidentId, JsonNode body) {
        FirstMessageRequest request = FirstMessageRequest.from(body);

        return transactionTemplate.execute(transaction -> {
            ProjectAccess access = projectWideAccess(actorId, projectId);
            IncidentRecord incident = lockIncident(projectId, incidentId);
            if (!incidentAccess.canSendFirstMessage(access, incident)) {
                throw new AccessDeniedException("Not the assigned investigator");
            }
            requireActiveInvestigation(incident);
            if (incident.version() != request.incidentVersion()) {
                throw IncidentErrors.staleVersion();
            }
            if (sessionRepository.findDefault(incidentId).isPresent()) {
                throw InvestigationErrors.defaultSessionExists();
            }
            ModelDefinition model = modelRegistry.findModel(request.modelId())
                    .orElseThrow(ModelErrors::modelNotFound);
            requireCallable(model);

            if (incident.status() == IncidentStatus.OPEN) {
                incidentManagement.startInvestigationByFirstMessage(actorId, incident);
            }
            UUID sessionId = sessionRepository.insert(incidentId, true, InvestigationSessionRepository.DEFAULT_TITLE,
                    model.id(), actorId);
            log.info("Investigation session created: sessionId={} incidentId={} userId={} modelId={}", sessionId,
                    incidentId, actorId, model.id());

            return admit(actorId, incident, sessionId, model, request.prompt());
        });
    }

    private AdmittedMessage admitMessage(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId,
            JsonNode body) {
        FollowUpMessageRequest request = FollowUpMessageRequest.from(body);

        return transactionTemplate.execute(transaction -> {
            ProjectAccess access = projectWideAccess(actorId, projectId);
            IncidentRecord incident = lockIncident(projectId, incidentId);
            if (!incidentAccess.canContinueInvestigation(access, incident)) {
                throw new AccessDeniedException("Not the assigned investigator");
            }
            InvestigationSession session = sessionRepository.find(incidentId, sessionId)
                    .orElseThrow(InvestigationErrors::sessionNotFound);
            if (incident.status() != IncidentStatus.INVESTIGATING) {
                throw InvestigationErrors.investigationNotActive();
            }
            if (session.version() != request.version()) {
                throw InvestigationErrors.sessionVersionConflict();
            }
            ModelDefinition model = modelRegistry.findModel(session.modelId())
                    .orElseThrow(ModelErrors::modelUnavailable);
            requireCallable(model);

            if (!sessionRepository.recordMessageAdmitted(session.id(), session.version())) {
                throw InvestigationErrors.sessionVersionConflict();
            }
            return admit(actorId, incident, session.id(), model, request.prompt());
        });
    }

    /** Commits the message pair and builds the call from the turns completed before it. */
    private AdmittedMessage admit(UUID actorId, IncidentRecord incident, UUID sessionId, ModelDefinition model,
            String prompt) {
        investigationReplies.expireAbandonedReplies(sessionId);
        if (messageRepository.hasPendingReply(sessionId)) {
            throw InvestigationErrors.replyPending();
        }

        List<ConversationTurn> earlierTurns = completedTurnsOf(messageRepository.listAll(sessionId));
        UUID replyId = messageRepository.insertPair(sessionId, prompt, model.id());
        log.info("Investigation message accepted: sessionId={} messageId={} userId={}", sessionId, replyId, actorId);

        ModelCall call = new ModelCall(model, earlierTurns, prompt, incident.projectId(), actorId);
        return new AdmittedMessage(incident.projectId(), incident.id(), sessionId, replyId, call);
    }

    /**
     * The pairs whose reply completed, in order. A failed, interrupted, or pending reply
     * leaves out both its messages, so the model never sees a question without its answer.
     */
    static List<ConversationTurn> completedTurnsOf(List<InvestigationMessage> messages) {
        List<ConversationTurn> turns = new ArrayList<>();
        for (int index = 0; index + 1 < messages.size(); index++) {
            InvestigationMessage question = messages.get(index);
            InvestigationMessage answer = messages.get(index + 1);
            if (question.role() == MessageRole.USER && answer.role() == MessageRole.ASSISTANT
                    && answer.sequence() == question.sequence() + 1 && answer.status() == MessageStatus.COMPLETE) {
                turns.add(new ConversationTurn(TurnRole.USER, question.content()));
                turns.add(new ConversationTurn(TurnRole.ASSISTANT, answer.content()));
                index++;
            }
        }
        return turns;
    }

    /** The incident, if the actor may read its investigation history. */
    IncidentRecord readableIncident(UUID actorId, UUID projectId, UUID incidentId) {
        ProjectAccess access = projectWideAccess(actorId, projectId);
        IncidentRecord incident = incidentRepository.find(projectId, incidentId)
                .orElseThrow(IncidentErrors::incidentNotFound);
        if (!incidentAccess.canViewInvestigationHistory(access, incident)) {
            throw new AccessDeniedException("Not allowed to read the investigation");
        }
        return incident;
    }

    /**
     * As for single incidents: only a project-wide reader may look an incident up. So a
     * stakeholder's shared incident grant never reveals a session, not even its title.
     */
    ProjectAccess projectWideAccess(UUID actorId, UUID projectId) {
        ProjectAccess access = incidentAccess.load(actorId, projectId);
        if (incidentAccess.requireReadable(access) != Visibility.PROJECT) {
            throw new AccessDeniedException("Not shared");
        }
        return access;
    }

    IncidentRecord lockIncident(UUID projectId, UUID incidentId) {
        return incidentRepository.lockForUpdate(projectId, incidentId).orElseThrow(IncidentErrors::incidentNotFound);
    }

    private static void requireActiveInvestigation(IncidentRecord incident) {
        if (!incident.status().acceptsInvestigationMessages()) {
            throw InvestigationErrors.investigationNotActive();
        }
    }

    /** No other model is ever chosen instead. */
    void requireCallable(ModelDefinition model) {
        if (!model.isAvailable() || !modelInvoker.isSupported(model)) {
            throw ModelErrors.modelUnavailable();
        }
    }

    InvestigationSessionView viewOf(InvestigationSession session) {
        boolean modelAvailable = modelRegistry.findModel(session.modelId())
                .filter(model -> model.isAvailable() && modelInvoker.isSupported(model))
                .isPresent();
        return InvestigationSessionView.from(session, modelAvailable);
    }
}
