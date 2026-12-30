package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationSession;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.InvestigationSessionView;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.NewSessionRequest;
import dev.xiaohanglyu.incidentcopilot.investigation.dto.SessionUpdateRequest;
import dev.xiaohanglyu.incidentcopilot.investigation.exception.InvestigationErrors;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationMessageRepository;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationSessionRepository;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelCallability;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logStartAndCompletion;

/**
 * Session management (spec 010): listing, opening, New Chat, renaming, and changing the
 * model. None of it calls a model, and none of it changes the incident or its version.
 *
 * <p>Reads use the same checks as 009's history. Every write holds the incident's lock, as
 * a Send's admission does, so a model change and a Send in the same session are taken one
 * at a time, and the session version decides which of them saw the other.
 */
@Service
public class InvestigationSessions {

    private static final Logger log = LoggerFactory.getLogger(InvestigationSessions.class);

    private final InvestigationAccess investigationAccess;
    private final InvestigationSessionRepository sessionRepository;
    private final InvestigationMessageRepository messageRepository;
    private final InvestigationReplies investigationReplies;
    private final ModelRegistry modelRegistry;
    private final ModelCallability modelCallability;
    private final TransactionTemplate transactionTemplate;

    InvestigationSessions(InvestigationAccess investigationAccess, InvestigationSessionRepository sessionRepository,
            InvestigationMessageRepository messageRepository, InvestigationReplies investigationReplies,
            ModelRegistry modelRegistry, ModelCallability modelCallability, TransactionTemplate transactionTemplate) {
        this.investigationAccess = investigationAccess;
        this.sessionRepository = sessionRepository;
        this.messageRepository = messageRepository;
        this.investigationReplies = investigationReplies;
        this.modelRegistry = modelRegistry;
        this.modelCallability = modelCallability;
        this.transactionTemplate = transactionTemplate;
    }

    /** The incident's default session, or empty when it has no session yet. */
    public Optional<InvestigationSessionView> getDefault(UUID actorId, UUID projectId, UUID incidentId) {
        investigationAccess.requireReadable(actorId, projectId, incidentId);

        return sessionRepository.findDefault(incidentId).map(this::viewOf);
    }

    /** A page of the incident's sessions, newest first. */
    public PageResponse<InvestigationSessionView> list(UUID actorId, UUID projectId, UUID incidentId,
            PageQuery page) {
        investigationAccess.requireReadable(actorId, projectId, incidentId);

        PageResponse<InvestigationSession> sessions = sessionRepository.listPage(incidentId, page);
        return new PageResponse<>(sessions.content().stream().map(this::viewOf).toList(),
                sessions.page(), sessions.size(), sessions.totalElements(), sessions.totalPages());
    }

    public InvestigationSessionView get(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId) {
        investigationAccess.requireReadable(actorId, projectId, incidentId);

        return sessionRepository.find(incidentId, sessionId).map(this::viewOf)
                .orElseThrow(InvestigationErrors::sessionNotFound);
    }

    /**
     * New Chat: an empty session with the chosen model. The incident's first session
     * becomes its default, decided under the same lock as a first Send.
     */
    public InvestigationSessionView create(UUID actorId, UUID projectId, UUID incidentId, JsonNode body) {
        NewSessionRequest request = NewSessionRequest.from(body);

        UUID sessionId = transactionTemplate.execute(transaction -> {
            logStartAndCompletion(log, "Investigation session creation", "actorId={} projectId={} incidentId={}",
                    actorId, projectId, incidentId);

            IncidentRecord incident = investigationAccess.lockForNewSession(actorId, projectId, incidentId);
            investigationAccess.requireInvestigating(incident);
            ModelDefinition model = modelRegistry.findModel(request.modelId())
                    .orElseThrow(ModelErrors::modelNotFound);
            modelCallability.requireCallable(model);

            boolean isDefault = sessionRepository.findDefault(incident.id()).isEmpty();
            String title = request.title() == null ? InvestigationSessionRepository.NEW_CHAT_TITLE : request.title();
            UUID created = sessionRepository.insert(incident.id(), isDefault, title, model.id(), actorId);
            logAfterCommit(() -> log.info(
                    "Investigation session created: sessionId={} incidentId={} userId={} modelId={}", created,
                    incident.id(), actorId, model.id()));
            return created;
        });

        return get(actorId, projectId, incidentId, sessionId);
    }

    /**
     * Renames the session or changes its model for later turns. A model change waits for
     * no reply: it is refused while one is pending.
     */
    public InvestigationSessionView update(UUID actorId, UUID projectId, UUID incidentId, UUID sessionId,
            JsonNode body) {
        SessionUpdateRequest request = SessionUpdateRequest.from(body);

        transactionTemplate.executeWithoutResult(transaction -> {
            logStartAndCompletion(log, "Investigation session update",
                    "actorId={} projectId={} incidentId={} sessionId={}", actorId, projectId, incidentId, sessionId);

            IncidentRecord incident = investigationAccess.lockForExistingSession(actorId, projectId, incidentId);
            investigationAccess.requireInvestigating(incident);
            InvestigationSession session = sessionRepository.find(incident.id(), sessionId)
                    .orElseThrow(InvestigationErrors::sessionNotFound);
            if (session.version() != request.version()) {
                throw InvestigationErrors.sessionVersionConflict();
            }

            boolean updated;
            if (request.title() != null) {
                updated = sessionRepository.updateTitle(session.id(), session.version(), request.title());
            } else {
                ModelDefinition model = modelRegistry.findModel(request.modelId())
                        .orElseThrow(ModelErrors::modelNotFound);
                modelCallability.requireCallable(model);
                investigationReplies.expireAbandonedReplies(session.id());
                if (messageRepository.hasPendingReply(session.id())) {
                    throw InvestigationErrors.replyPending();
                }
                updated = sessionRepository.updateModel(session.id(), session.version(), model.id());
            }
            if (!updated) {
                throw InvestigationErrors.sessionVersionConflict();
            }
            logAfterCommit(() -> log.info("Investigation session updated: sessionId={} userId={} change={}",
                    session.id(), actorId, request.title() != null ? "TITLE" : "MODEL"));
        });

        return get(actorId, projectId, incidentId, sessionId);
    }

    private InvestigationSessionView viewOf(InvestigationSession session) {
        boolean modelAvailable = modelRegistry.findModel(session.modelId())
                .filter(modelCallability::isCallable)
                .isPresent();
        return InvestigationSessionView.from(session, modelAvailable);
    }
}
