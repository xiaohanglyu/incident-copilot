package dev.xiaohanglyu.incidentcopilot.investigation.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.exception.IncidentErrors;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess.ProjectAccess;
import dev.xiaohanglyu.incidentcopilot.investigation.exception.InvestigationErrors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * The access checks and incident lock that chat and session management share. Access is
 * read again on every call, before the incident is looked up.
 *
 * <p>The lock methods must run inside the caller's transaction, which holds the lock until
 * it ends.
 */
@Component
class InvestigationAccess {

    private final IncidentAccess incidentAccess;
    private final IncidentRepository incidentRepository;

    InvestigationAccess(IncidentAccess incidentAccess, IncidentRepository incidentRepository) {
        this.incidentAccess = incidentAccess;
        this.incidentRepository = incidentRepository;
    }

    /**
     * The incident, if the actor may read its investigation history.
     */
    IncidentRecord requireReadable(UUID actorId, UUID projectId, UUID incidentId) {
        ProjectAccess access = incidentAccess.requireProjectWideReadable(actorId, projectId);
        IncidentRecord incident = incidentRepository.find(projectId, incidentId)
                .orElseThrow(IncidentErrors::incidentNotFound);

        if (!incidentAccess.canViewInvestigationHistory(access, incident)) {
            throw new AccessDeniedException("Not allowed to read the investigation");
        }
        return incident;
    }

    /**
     * The locked incident, if the actor may create a session in it: by a first Send or New Chat.
     */
    IncidentRecord lockForNewSession(UUID actorId, UUID projectId, UUID incidentId) {
        ProjectAccess access = incidentAccess.requireProjectWideReadable(actorId, projectId);
        IncidentRecord incident = lockIncident(projectId, incidentId);

        if (!incidentAccess.canSendFirstMessage(access, incident)) {
            throw notInvestigator();
        }
        return incident;
    }

    /**
     * The locked incident, if the actor may send in, rename, or change the model of its sessions.
     */
    IncidentRecord lockForExistingSession(UUID actorId, UUID projectId, UUID incidentId) {
        ProjectAccess access = incidentAccess.requireProjectWideReadable(actorId, projectId);
        IncidentRecord incident = lockIncident(projectId, incidentId);

        if (!incidentAccess.canContinueInvestigation(access, incident)) {
            throw notInvestigator();
        }
        return incident;
    }

    /**
     * Refuses an incident that is not under investigation, including one still OPEN.
     */
    void requireInvestigating(IncidentRecord incident) {
        if (incident.status() != IncidentStatus.INVESTIGATING) {
            throw InvestigationErrors.investigationNotActive();
        }
    }

    private IncidentRecord lockIncident(UUID projectId, UUID incidentId) {
        return incidentRepository.lockForUpdate(projectId, incidentId).orElseThrow(IncidentErrors::incidentNotFound);
    }

    private static AccessDeniedException notInvestigator() {
        return new AccessDeniedException("Not the assigned investigator");
    }
}
