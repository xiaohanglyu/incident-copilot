package dev.xiaohanglyu.incidentcopilot.access.domain;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Everything an actor holds, read from PostgreSQL for the current request.
 *
 * @param userId the actor's local user ID
 * @param globalRoles roles that apply in every project
 * @param projectRoles roles by project, for active and disabled projects alike;
 *        the access policy decides what a disabled project still allows
 */
public record Grants(UUID userId, Set<Role> globalRoles, Map<UUID, Set<Role>> projectRoles) {

    public Grants {
        globalRoles = Set.copyOf(globalRoles);
        projectRoles = Map.copyOf(projectRoles);
    }

    public Set<Role> rolesIn(UUID projectId) {
        return projectRoles.getOrDefault(projectId, Set.of());
    }

    /**
     * The same actor with its project roles left out.
     */
    Grants globalOnly() {
        return new Grants(userId, globalRoles, Map.of());
    }
}
