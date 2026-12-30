package dev.xiaohanglyu.incidentcopilot.tool.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentAccess;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationSessionRepository;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;
import dev.xiaohanglyu.incidentcopilot.tool.exception.ToolErrors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
class ToolAccess {
    private final IncidentAccess access;
    private final IncidentRepository incidents;
    private final InvestigationSessionRepository sessions;

    ToolAccess(IncidentAccess access, IncidentRepository incidents, InvestigationSessionRepository sessions) {
        this.access = access;
        this.incidents = incidents;
        this.sessions = sessions;
    }

    IncidentAccess.ProjectAccess authorize(UUID actor, InvestigationScope scope) {
        IncidentAccess.ProjectAccess project;
        try {
            project = access.load(actor, scope.projectId());
        } catch (AccessDeniedException denied) {
            throw ToolErrors.denied();
        } catch (ApiException failure) {
            if ("PROJECT_NOT_FOUND".equals(failure.code())) {
                throw ToolErrors.denied();
            }
            throw failure;
        }

        var incident = incidents.find(scope.projectId(), scope.incidentId()).orElseThrow(ToolErrors::denied);

        if (project.projectStatus() != AccountStatus.ACTIVE || !actor.equals(incident.investigator().id())
                || !access.canContinueInvestigation(project, incident)
                || sessions.find(scope.incidentId(), scope.sessionId()).isEmpty()) {
            throw ToolErrors.denied();
        }

        if (incident.status() != IncidentStatus.INVESTIGATING) {
            throw ToolErrors.inactive();
        }
        return project;
    }

    boolean hasPermissions(IncidentAccess.ProjectAccess project, CopilotToolDefinition tool) {
        try {
            requirePermissions(project, tool);
            return true;
        } catch (ApiException denied) {
            return false;
        }
    }

    void requirePermissions(IncidentAccess.ProjectAccess project, CopilotToolDefinition tool) {
        for (var requirement : tool.requiredPermissions()) {
            if (requirement.equals(CopilotToolDefinition.CONTINUE)) {
                // Already checked against the assigned investigator before lookup.
                continue;
            }

            if (!requirement.equals(CopilotToolDefinition.VIEW)) {
                throw ToolErrors.denied();
            }

            // The incident service applies this visibility to each target and before counting matches.
            try {
                access.requireReadable(project);
            } catch (AccessDeniedException denied) {
                throw ToolErrors.denied();
            }
        }
    }
}
