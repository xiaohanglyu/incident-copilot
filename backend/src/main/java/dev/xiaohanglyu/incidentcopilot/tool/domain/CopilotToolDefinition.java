package dev.xiaohanglyu.incidentcopilot.tool.domain;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;

public record CopilotToolDefinition(String name, String description, ToolSource source, RiskLevel riskLevel,
        List<ToolPermission> requiredPermissions, boolean available) {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    public static final ToolPermission CONTINUE = new ToolPermission(Permission.CONTINUE_INVESTIGATION,
            ToolPermissionTarget.CURRENT_INCIDENT);
    public static final ToolPermission VIEW = new ToolPermission(Permission.VIEW_INCIDENT,
            ToolPermissionTarget.RETURNED_INCIDENTS);
    public static final List<ToolPermission> GENERAL = List.of(CONTINUE);
    public static final List<ToolPermission> INCIDENT = List.of(CONTINUE, VIEW);

    public CopilotToolDefinition {
        Objects.requireNonNull(name, "name");

        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Tool name must be lower snake case: " + name);
        }

        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Tool " + name + " has no description");
        }
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(riskLevel, "riskLevel");
        requiredPermissions = List.copyOf(requiredPermissions);

        if (!requiredPermissions.contains(CONTINUE)) {
            throw new IllegalArgumentException("Missing investigation prerequisite");
        }
    }

    public static CopilotToolDefinition builtIn(String name, String description, List<ToolPermission> permissions) {
        return new CopilotToolDefinition(name, description, ToolSource.BUILT_IN, RiskLevel.READ_ONLY,
                permissions, true);
    }

    public CopilotToolDefinition unavailable() {
        return new CopilotToolDefinition(name, description, source, riskLevel, requiredPermissions, false);
    }
}
