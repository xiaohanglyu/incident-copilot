package dev.xiaohanglyu.incidentcopilot.incident.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope;
import dev.xiaohanglyu.incidentcopilot.access.domain.ResourceFacts;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.repository.GrantRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessPolicy;
import dev.xiaohanglyu.incidentcopilot.access.security.PermissionMatrix;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRecord;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * The access decisions of spec 008, made from grants and project status read again for
 * every request. Everything goes through {@link AccessPolicy}, plus one rule of 003: a
 * disabled project stays readable to admins, who alone may inspect it.
 *
 * <p>An unknown project is a 404 only for an actor who could read incidents in every
 * project, as {@link AccessGuard} does for projects; anyone else gets 403.
 */
@Component
public class IncidentAccess {

    private final AccessGuard accessGuard;
    private final GrantRepository grantRepository;

    IncidentAccess(AccessGuard accessGuard, GrantRepository grantRepository) {
        this.accessGuard = accessGuard;
        this.grantRepository = grantRepository;
    }

    /**
     * Which incidents of a project the actor may read.
     */
    public enum Visibility {
        /**
         * Every incident in the project.
         */
        PROJECT,

        /**
         * Only incidents explicitly shared with the actor.
         */
        SHARED_ONLY
    }

    /**
     * The actor and the project, as one request sees them.
     */
    public record ProjectAccess(Grants grants, UUID projectId, AccountStatus projectStatus) {
    }

    /**
     * Reads the actor's grants and the project's status, or refuses an unknown project.
     */
    public ProjectAccess load(UUID actorId, UUID projectId) {
        Grants grants = accessGuard.grantsOf(actorId);
        AccountStatus projectStatus = projectStatus(projectId);

        if (projectStatus == null) {
            if (AccessPolicy.isAllowedEverywhere(grants, Permission.VIEW_INCIDENT)) {
                throw AccessErrors.projectNotFound();
            }
            throw denied();
        }
        return new ProjectAccess(grants, projectId, projectStatus);
    }

    /**
     * Loads the actor's access and requires project-wide incident read, as every lookup
     * of a single incident or its investigation does. Sharing with stakeholders comes
     * later, so a shared-only reader has no incident to open yet, and learns nothing
     * about which incidents or sessions exist.
     */
    public ProjectAccess requireProjectWideReadable(UUID actorId, UUID projectId) {
        ProjectAccess access = load(actorId, projectId);

        if (requireReadable(access) != Visibility.PROJECT) {
            throw denied();
        }
        return access;
    }

    /**
     * Which incidents the actor may read, for a list; single incidents need {@link #requireProjectWideReadable}.
     */
    public Visibility requireReadable(ProjectAccess access) {
        ResourceFacts project = ResourceFacts.project(access.projectId(), access.projectStatus());

        if (AccessPolicy.isAllowed(access.grants(), Permission.VIEW_INCIDENT, project)) {
            return Visibility.PROJECT;
        }

        if (access.projectStatus() == AccountStatus.DISABLED
                && AccessPolicy.isAllowedEverywhere(access.grants(), Permission.VIEW_INCIDENT)) {
            return Visibility.PROJECT;
        }

        if (access.projectStatus() == AccountStatus.ACTIVE && hasSharedReadIn(access)) {
            return Visibility.SHARED_ONLY;
        }
        throw denied();
    }

    void requireCreatable(ProjectAccess access) {
        ResourceFacts project = ResourceFacts.project(access.projectId(), access.projectStatus());

        if (!AccessPolicy.isAllowed(access.grants(), Permission.CREATE_INCIDENT, project)) {
            throw denied();
        }
    }

    /**
     * Whether the actor may edit the incident's details or change its status.
     */
    public boolean canManage(ProjectAccess access, IncidentRecord incident) {
        return isAllowed(access, Permission.MANAGE_INCIDENT_STATUS, incident);
    }

    /**
     * Whether the actor may read the incident's investigation conversations. As with
     * incidents, a disabled project stays readable to admins only.
     */
    public boolean canViewInvestigationHistory(ProjectAccess access, IncidentRecord incident) {
        if (isAllowed(access, Permission.VIEW_INVESTIGATION_HISTORY, incident)) {
            return true;
        }
        return access.projectStatus() == AccountStatus.DISABLED
                && AccessPolicy.isAllowedEverywhere(access.grants(), Permission.VIEW_INVESTIGATION_HISTORY);
    }

    /**
     * Whether the actor may send the message that creates the default session. In OPEN it
     * also starts the investigation, so it needs the right to change the status too.
     */
    public boolean canSendFirstMessage(ProjectAccess access, IncidentRecord incident) {
        boolean canStart = isAllowed(access, Permission.START_INVESTIGATION, incident)
                && canContinueInvestigation(access, incident);

        if (incident.status() == IncidentStatus.OPEN) {
            return canStart && canManage(access, incident);
        }
        return canStart;
    }

    /**
     * Whether the actor may send in an existing session: only the assigned investigator.
     */
    public boolean canContinueInvestigation(ProjectAccess access, IncidentRecord incident) {
        return isAllowed(access, Permission.CONTINUE_INVESTIGATION, incident);
    }

    private static boolean isAllowed(ProjectAccess access, Permission permission, IncidentRecord incident) {
        ResourceFacts facts = ResourceFacts.incident(access.projectId(), access.projectStatus(),
                incident.investigator().id(), false, false);
        return AccessPolicy.isAllowed(access.grants(), permission, facts);
    }

    void requireManageable(ProjectAccess access, IncidentRecord incident) {
        if (!canManage(access, incident)) {
            throw denied();
        }
    }

    // A project role that may read incidents shared with its holder, such as a stakeholder's.
    private static boolean hasSharedReadIn(ProjectAccess access) {
        return access.grants().rolesIn(access.projectId()).stream()
                .anyMatch(role -> PermissionMatrix.scopeOf(role, Permission.VIEW_INCIDENT)
                        .filter(scope -> scope == PermissionScope.SHARED)
                        .isPresent());
    }

    private AccountStatus projectStatus(UUID projectId) {
        try {
            return grantRepository.findProjectStatus(projectId).orElse(null);
        } catch (DataAccessException exception) {
            throw AccessErrors.authorizationUnavailable();
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Not allowed");
    }
}
