package dev.xiaohanglyu.incidentcopilot.incident.service;

import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.config.IncidentProperties;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentDetails;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentEventType;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentNumber;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentTransition;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentActions;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentEventView;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentFilter;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentInput.DetailsChange;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentInput.StatusChange;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentSummary;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentView;
import dev.xiaohanglyu.incidentcopilot.incident.exception.IncidentErrors;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentEventRepository;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.Visibility;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCommit;
import static dev.xiaohanglyu.incidentcopilot.common.logging.TransactionLogging.logAfterCompletion;

/**
 * Reports, finds, corrects, and moves incidents through their lifecycle.
 *
 * <p>Every change is one transaction: the incident row, matched on its expected version
 * and raised by one, and the event for that new version. If either write fails, neither
 * is kept. Of two changes made from the same version, the database lets exactly one
 * through; the other gets a version conflict.
 *
 * <p>Access is checked before an incident is looked up, so an outsider learns nothing
 * about which incidents exist.
 */
@Service
public class IncidentManagement {

    private static final Logger log = LoggerFactory.getLogger(IncidentManagement.class);

    /** A new number, with a new UUID, at most this many times after the first. */
    static final int NUMBER_RETRIES = 3;

    private final IncidentRepository incidentRepository;
    private final IncidentEventRepository eventRepository;
    private final IncidentAccess incidentAccess;
    private final IncidentProperties properties;

    IncidentManagement(IncidentRepository incidentRepository, IncidentEventRepository eventRepository,
            IncidentAccess incidentAccess, IncidentProperties properties) {
        this.incidentRepository = incidentRepository;
        this.eventRepository = eventRepository;
        this.incidentAccess = incidentAccess;
        this.properties = properties;
    }

    /** Reports an OPEN incident, with the actor as its creator and investigator. */
    @Transactional
    public IncidentView create(UUID actorId, UUID projectId, IncidentDetails details) {
        log.debug("Incident report started: actorId={} projectId={}", actorId, projectId);
        logAfterCompletion(outcome -> log.debug(
                "Incident report finished: actorId={} projectId={} outcome={}",
                actorId, projectId, outcome));

        ProjectAccess access = incidentAccess.load(actorId, projectId);
        incidentAccess.requireCreatable(access);

        UUID incidentId = insertWithUniqueNumber(actorId, projectId, details);
        eventRepository.append(incidentId, 1, IncidentEventType.CREATED, actorId, null, IncidentStatus.OPEN, null);

        logAfterCommit(() -> log.info(
                "Incident reported: actorId={} projectId={} incidentId={} newStatus={}",
                actorId, projectId, incidentId, IncidentStatus.OPEN));

        return viewOf(access, find(projectId, incidentId));
    }

    /** The incidents the actor may read that match the filter, newest first. */
    public PageResponse<IncidentSummary> list(UUID actorId, UUID projectId, IncidentFilter filter, PageQuery page) {
        ProjectAccess access = incidentAccess.load(actorId, projectId);

        if (incidentAccess.requireReadable(access) == Visibility.SHARED_ONLY) {
            // Sharing incidents with stakeholders comes with a later feature. Until then
            // nothing is shared, so there is nothing to search, count, or page.
            return PageResponse.of(List.of(), page, 0);
        }
        return incidentRepository.list(projectId, filter, page);
    }

    public IncidentView get(UUID actorId, UUID projectId, UUID incidentId) {
        ProjectAccess access = incidentAccess.requireProjectWideReadable(actorId, projectId);
        return viewOf(access, find(projectId, incidentId));
    }

    public PageResponse<IncidentEventView> timeline(UUID actorId, UUID projectId, UUID incidentId,
            PageQuery page) {
        ProjectAccess access = incidentAccess.requireProjectWideReadable(actorId, projectId);
        IncidentRecord incident = find(access.projectId(), incidentId);
        return eventRepository.list(incident.id(), page);
    }

    /** Corrects reported details, leaving identity, assignment, and status as they are. */
    @Transactional
    public IncidentView updateDetails(UUID actorId, UUID projectId, UUID incidentId, DetailsChange change) {
        log.debug("Incident details update started: actorId={} projectId={} incidentId={}",
                actorId, projectId, incidentId);
        logAfterCompletion(outcome -> log.debug(
                "Incident details update finished: actorId={} projectId={} incidentId={} outcome={}",
                actorId, projectId, incidentId, outcome));

        ProjectAccess access = incidentAccess.requireProjectWideReadable(actorId, projectId);
        IncidentRecord incident = find(projectId, incidentId);
        incidentAccess.requireManageable(access, incident);

        requireVersion(incident, change.expectedVersion());
        if (!incident.status().isEditable()) {
            throw IncidentErrors.notEditable();
        }

        IncidentDetails details = change.applyTo(incident.details());
        if (!incidentRepository.updateDetails(projectId, incidentId, change.expectedVersion(), details)) {
            throw IncidentErrors.staleVersion();
        }
        eventRepository.append(incidentId, change.expectedVersion() + 1, IncidentEventType.DETAILS_UPDATED, actorId,
                null, null, null);

        return viewOf(access, find(projectId, incidentId));
    }

    /** Takes one lifecycle transition. Nothing else ever changes the status. */
    @Transactional
    public IncidentView changeStatus(UUID actorId, UUID projectId, UUID incidentId, StatusChange change) {
        log.debug("Incident status change started: actorId={} projectId={} incidentId={}",
                actorId, projectId, incidentId);
        logAfterCompletion(outcome -> log.debug(
                "Incident status change finished: actorId={} projectId={} incidentId={} outcome={}",
                actorId, projectId, incidentId, outcome));

        ProjectAccess access = incidentAccess.requireProjectWideReadable(actorId, projectId);
        IncidentRecord incident = find(projectId, incidentId);
        incidentAccess.requireManageable(access, incident);

        requireVersion(incident, change.expectedVersion());
        IncidentTransition transition = IncidentTransition.between(incident.status(), change.status())
                .orElseThrow(IncidentErrors::transitionNotAllowed);
        if (transition.isReasonRequired() && change.reason() == null) {
            throw IncidentErrors.reasonRequired();
        }
        if (blockerOf(transition) != null) {
            throw IncidentErrors.postmortemReviewRequired();
        }

        if (!incidentRepository.updateStatus(projectId, incidentId, change.expectedVersion(), incident.status(),
                transition.to())) {
            throw IncidentErrors.staleVersion();
        }
        eventRepository.append(incidentId, change.expectedVersion() + 1, IncidentEventType.STATUS_CHANGED, actorId,
                incident.status(), transition.to(), change.reason());

        logAfterCommit(() -> log.info(
                "Incident status changed: actorId={} projectId={} incidentId={} previousStatus={} newStatus={}",
                actorId, projectId, incidentId, incident.status(), transition.to()));

        return viewOf(access, find(projectId, incidentId));
    }

    /**
     * Starts the investigation because its first message was accepted: the same OPEN to
     * INVESTIGATING transition as the header action, raising the version by one and
     * recording one status event under the sender's identity. The caller holds the
     * incident's lock and has already checked access, status, and version.
     */
    public void startInvestigationByFirstMessage(UUID actorId, IncidentRecord incident) {
        log.debug("Incident status change started: actorId={} projectId={} incidentId={}", actorId,
                incident.projectId(), incident.id());
        logAfterCompletion(outcome -> log.debug(
                "Incident status change finished: actorId={} projectId={} incidentId={} outcome={}",
                actorId, incident.projectId(), incident.id(), outcome));

        IncidentTransition transition = IncidentTransition.START_INVESTIGATION;
        if (!incidentRepository.updateStatus(incident.projectId(), incident.id(), incident.version(),
                incident.status(), transition.to())) {
            throw IncidentErrors.staleVersion();
        }
        eventRepository.append(incident.id(), incident.version() + 1, IncidentEventType.STATUS_CHANGED, actorId,
                incident.status(), transition.to(), null);

        logAfterCommit(() -> log.info(
                "Incident status changed: actorId={} projectId={} incidentId={} previousStatus={} newStatus={}",
                actorId, incident.projectId(), incident.id(), incident.status(), transition.to()));
    }

    private UUID insertWithUniqueNumber(UUID actorId, UUID projectId, IncidentDetails details) {
        for (int attempt = 0; attempt <= NUMBER_RETRIES; attempt++) {
            UUID incidentId = incidentRepository.generateId();
            if (incidentRepository.insert(incidentId, IncidentNumber.of(incidentId), projectId, details, actorId)) {
                return incidentId;
            }
        }
        throw IncidentErrors.numberUnavailable();
    }

    private IncidentRecord find(UUID projectId, UUID incidentId) {
        return incidentRepository.find(projectId, incidentId).orElseThrow(IncidentErrors::incidentNotFound);
    }

    private static void requireVersion(IncidentRecord incident, long expectedVersion) {
        if (incident.version() != expectedVersion) {
            throw IncidentErrors.staleVersion();
        }
    }

    /** Why the transition cannot be taken yet, or null when it can. */
    private String blockerOf(IncidentTransition transition) {
        if (transition == IncidentTransition.CLOSE && properties.postmortemReviewRequired()) {
            return IncidentErrors.POSTMORTEM_REVIEW_REQUIRED;
        }
        return null;
    }

    private IncidentView viewOf(ProjectAccess access, IncidentRecord incident) {
        IncidentDetails details = incident.details();
        return new IncidentView(incident.id(), incident.incidentNumber(), incident.projectId(), details.title(),
                details.description(), details.severity(), incident.status(), details.affectedServices(),
                details.symptoms(), details.occurredAt(), details.additionalContext(), incident.createdBy(),
                incident.investigator(), incident.createdAt(), incident.updatedAt(), incident.version(),
                actionsOf(access, incident));
    }

    private IncidentActions actionsOf(ProjectAccess access, IncidentRecord incident) {
        boolean canViewInvestigationHistory = incidentAccess.canViewInvestigationHistory(access, incident);
        boolean canSendInvestigationMessage = incident.status().acceptsInvestigationMessages()
                && incidentAccess.canSendFirstMessage(access, incident);

        if (!incidentAccess.canManage(access, incident)) {
            return new IncidentActions(false, List.of(), canViewInvestigationHistory, canSendInvestigationMessage);
        }
        List<IncidentActions.Action> transitions = IncidentTransition.from(incident.status()).stream()
                .map(transition -> new IncidentActions.Action(transition, transition.to(),
                        transition.isReasonRequired(), blockerOf(transition)))
                .toList();
        return new IncidentActions(incident.status().isEditable(), transitions, canViewInvestigationHistory,
                canSendInvestigationMessage);
    }
}
