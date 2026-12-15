package dev.xiaohanglyu.incidentcopilot.access;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The JSON bodies of the access management API. */
final class AccessViews {

    private AccessViews() {
    }

    /** A role the current user holds; {@code projectId} is null for a global role. */
    record RoleAssignment(Role role, UUID projectId) {
    }

    /** A permission the current user holds; {@code projectId} is null when it comes from a global role. */
    record PermissionGrant(Permission permission, PermissionScope scope, UUID projectId) {
    }

    record RoleDefinition(Role code, RoleScope scope) {
    }

    record UserSummary(UUID id, String displayName, String email, AccountStatus status, List<Role> globalRoles,
            Instant lastLoginAt, Instant createdAt) {
    }

    record UserDetail(UUID id, String displayName, String email, AccountStatus status, List<Role> globalRoles,
            Instant lastLoginAt, Instant createdAt, Instant updatedAt, Instant disabledAt, UUID disabledBy) {
    }

    record ProjectView(UUID id, String name, String description, AccountStatus status, UUID createdBy,
            Instant createdAt, Instant updatedAt) {
    }

    record MemberView(UUID userId, String displayName, String email, AccountStatus status, List<Role> roles) {
    }

    record RolesRequest(List<String> roles) {
    }

    record StatusRequest(String status) {
    }

    record CreateProjectRequest(String name, String description, List<UUID> ownerIds) {
    }
}
