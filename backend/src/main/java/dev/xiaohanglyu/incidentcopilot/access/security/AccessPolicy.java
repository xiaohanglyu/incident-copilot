package dev.xiaohanglyu.incidentcopilot.access.security;

import java.util.HashSet;
import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope;
import dev.xiaohanglyu.incidentcopilot.access.domain.ResourceFacts;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.domain.RoleScope;

/**
 * Decides whether an actor may use a permission on a target. Deny is the default: an
 * unresolved project, a permission no held role lists, or a scope condition that is not
 * met all deny.
 *
 * <p>Grants combine only within the target's project plus global roles, so an owner of
 * one project gains nothing in a project where they are a stakeholder. A disabled
 * project keeps only maintenance by admins; operations inside it are blocked for
 * everyone. AI- and tool-initiated operations go through this same check.
 */
public final class AccessPolicy {

    private AccessPolicy() {
    }

    public static boolean isAllowed(Grants grants, Permission permission, ResourceFacts facts) {
        if (permission.isPlatformWide()) {
            return grants.globalRoles().stream().anyMatch(role -> isGrantedEverywhere(role, permission));
        }

        if (facts.projectId() == null || facts.projectStatus() == null) {
            return false;
        }
        boolean isProjectActive = facts.projectStatus() == AccountStatus.ACTIVE;

        if (!isProjectActive && !permission.isProjectMaintenance()) {
            return false;
        }
        Set<Role> applicableRoles = new HashSet<>(grants.globalRoles());

        if (isProjectActive) {
            applicableRoles.addAll(grants.rolesIn(facts.projectId()));
        }
        return applicableRoles.stream()
                .anyMatch(role -> PermissionMatrix.scopeOf(role, permission)
                        .filter(scope -> isSatisfied(scope, role, grants, facts))
                        .isPresent());
    }

    /**
     * Whether the actor holds the permission in every project, whatever its facts.
     */
    public static boolean isAllowedEverywhere(Grants grants, Permission permission) {
        return grants.globalRoles().stream().anyMatch(role -> isGrantedEverywhere(role, permission));
    }

    private static boolean isGrantedEverywhere(Role role, Permission permission) {
        return role.scope() == RoleScope.GLOBAL && PermissionMatrix.scopeOf(role, permission)
                .filter(scope -> scope == PermissionScope.ALL)
                .isPresent();
    }

    private static boolean isSatisfied(PermissionScope scope, Role role, Grants grants, ResourceFacts facts) {
        return switch (scope) {
            case ALL -> role.scope() == RoleScope.GLOBAL;
            case PROJECT -> role.scope() == RoleScope.PROJECT;
            case OWN -> facts.investigatorId() != null && facts.investigatorId().equals(grants.userId());
            case SHARED -> facts.isSharedWithActor();
            case PUBLISHED -> facts.isSharedWithActor() && facts.isPublished();
        };
    }
}
