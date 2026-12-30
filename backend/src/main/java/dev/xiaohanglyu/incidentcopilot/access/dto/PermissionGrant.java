package dev.xiaohanglyu.incidentcopilot.access.dto;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.PermissionScope;

/**
 * A permission the current user holds; {@code projectId} is null when it comes from a global role.
 */
public record PermissionGrant(Permission permission, PermissionScope scope, UUID projectId) {
}
