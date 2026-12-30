package dev.xiaohanglyu.incidentcopilot.mcp.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A template that has not been deleted, with its latest version.
 */
public record McpTemplate(UUID id, String name, boolean enabled, Instant createdAt, Instant updatedAt,
        McpTemplateVersion latestVersion) {
}
