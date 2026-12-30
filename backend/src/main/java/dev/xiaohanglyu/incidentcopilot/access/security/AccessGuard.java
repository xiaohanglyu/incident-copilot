package dev.xiaohanglyu.incidentcopilot.access.security;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.ResourceFacts;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.repository.GrantRepository;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Answers {@code @PreAuthorize} expressions, and the rechecks writes make inside their
 * transaction. Grants and project status are read from PostgreSQL on every call, so a
 * change applies to the next request on every instance.
 *
 * <p>An unknown project denies everyone except an actor who holds the permission in
 * every project; that actor then gets the 404 from the handler. Anyone else gets 403,
 * which reveals nothing about the project.
 */
@Component("accessGuard")
public class AccessGuard {

    private final GrantRepository grantRepository;

    AccessGuard(GrantRepository grantRepository) {
        this.grantRepository = grantRepository;
    }

    /**
     * For a permission that is not about any one project.
     */
    public boolean hasPermission(Authentication authentication, String permission) {
        return isAllowed(actorId(authentication), Permission.valueOf(permission), null);
    }

    public boolean hasProjectPermission(Authentication authentication, UUID projectId, String permission) {
        return isAllowed(actorId(authentication), Permission.valueOf(permission), projectId);
    }

    /**
     * Like {@link #hasProjectPermission}, but a disabled project denies everyone, admins
     * included. For work inside a project that only maintenance permissions guard, such
     * as Project Chat under {@code VIEW_PROJECT}.
     */
    public boolean hasActiveProjectPermission(Authentication authentication, UUID projectId, String permission) {
        UUID actorId = actorId(authentication);
        try {
            if (grantRepository.findProjectStatus(projectId).filter(status -> status != AccountStatus.ACTIVE)
                    .isPresent()) {
                return false;
            }
        } catch (DataAccessException exception) {
            throw AccessErrors.authorizationUnavailable();
        }
        return isAllowed(actorId, Permission.valueOf(permission), projectId);
    }

    /**
     * Throws unless the actor holds the permission, read again from the database.
     */
    public void require(UUID actorId, Permission permission, UUID projectId) {
        if (!isAllowed(actorId, permission, projectId)) {
            throw new AccessDeniedException("Not allowed");
        }
    }

    public Grants grantsOf(UUID actorId) {
        try {
            return grantRepository.findGrants(actorId);
        } catch (DataAccessException exception) {
            throw AccessErrors.authorizationUnavailable();
        }
    }

    static UUID actorId(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return user.userId();
        }
        throw new AccessDeniedException("No signed-in user");
    }

    /**
     * Whether the actor holds the permission, read again from the database.
     */
    public boolean isAllowed(UUID actorId, Permission permission, UUID projectId) {
        try {
            Grants grants = grantRepository.findGrants(actorId);

            if (permission.isPlatformWide()) {
                return AccessPolicy.isAllowed(grants, permission, ResourceFacts.platform());
            }
            return grantRepository.findProjectStatus(projectId)
                    .map(status -> AccessPolicy.isAllowed(grants, permission, ResourceFacts.project(projectId, status)))
                    .orElseGet(() -> AccessPolicy.isAllowedEverywhere(grants, permission));
        } catch (DataAccessException exception) {
            throw AccessErrors.authorizationUnavailable();
        }
    }
}
