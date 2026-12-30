package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Role;

/**
 * A role the current user holds; {@code projectId} is null for a global role.
 */
public record RoleAssignment(Role role, UUID projectId) {
}
