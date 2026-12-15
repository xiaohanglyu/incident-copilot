package dev.xiaohanglyu.incidentcopilot.access;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.AccessViews.PermissionGrant;
import dev.xiaohanglyu.incidentcopilot.access.AccessViews.RoleAssignment;
import dev.xiaohanglyu.incidentcopilot.access.AccessViews.RoleDefinition;
import org.springframework.stereotype.Service;

/**
 * Tells a user what they hold, so a client can shape its UI. It never decides access to
 * a resource: {@link AccessPolicy} does that, with the resource's facts.
 *
 * <p>Sorted by project ID with global grants (null) first, then by code. Project IDs
 * compare as their lowercase text, which matches PostgreSQL's UUID order.
 */
@Service
class AccessDiscovery {

    private static final Comparator<UUID> PROJECT_ORDER = Comparator.nullsFirst(Comparator.comparing(UUID::toString));

    private final GrantRepository grantRepository;

    AccessDiscovery(GrantRepository grantRepository) {
        this.grantRepository = grantRepository;
    }

    PageResponse<RoleAssignment> findRoles(UUID userId, Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of());
        return PageResponse.slice(sortedRoles(userId), page);
    }

    PageResponse<PermissionGrant> findPermissions(UUID userId, Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of());
        Set<PermissionGrant> grants = new LinkedHashSet<>();
        for (RoleAssignment assignment : sortedRoles(userId)) {
            PermissionMatrix.permissionsOf(assignment.role()).forEach((permission, scope) ->
                    grants.add(new PermissionGrant(permission, scope, assignment.projectId())));
        }
        List<PermissionGrant> sorted = grants.stream()
                .sorted(Comparator.comparing(PermissionGrant::projectId, PROJECT_ORDER)
                        .thenComparing(grant -> grant.permission().name())
                        .thenComparing(grant -> grant.scope().name()))
                .toList();
        return PageResponse.slice(sorted, page);
    }

    static PageResponse<RoleDefinition> findRoleDefinitions(Map<String, String> parameters) {
        PageQuery page = PageQuery.from(parameters, Set.of());
        List<RoleDefinition> definitions = java.util.Arrays.stream(Role.values())
                .sorted(Rows.BY_CODE)
                .map(role -> new RoleDefinition(role, role.scope()))
                .toList();
        return PageResponse.slice(definitions, page);
    }

    private List<RoleAssignment> sortedRoles(UUID userId) {
        return grantRepository.findDiscoverableRoles(userId).stream()
                .distinct()
                .sorted(Comparator.comparing(RoleAssignment::projectId, PROJECT_ORDER)
                        .thenComparing(assignment -> assignment.role().name()))
                .toList();
    }
}
