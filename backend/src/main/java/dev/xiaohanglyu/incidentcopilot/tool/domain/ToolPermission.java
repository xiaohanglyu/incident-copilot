package dev.xiaohanglyu.incidentcopilot.tool.domain;

import java.util.Objects;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;

/**
 * A permission the caller must hold, and on what, for the tool to run.
 */
public record ToolPermission(Permission permission, ToolPermissionTarget target) {

    public ToolPermission {
        Objects.requireNonNull(permission, "permission");
        Objects.requireNonNull(target, "target");
    }
}
