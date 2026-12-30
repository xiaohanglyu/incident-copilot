package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplate;

/**
 * A template with the settings of its latest version.
 */
public record McpTemplateView(UUID id, String name, boolean enabled, Instant createdAt, Instant updatedAt,
        McpTemplateVersionView latestVersion) {

    public static McpTemplateView createFrom(McpTemplate template) {
        return new McpTemplateView(template.id(), template.name(), template.enabled(), template.createdAt(),
                template.updatedAt(), McpTemplateVersionView.createFrom(template.latestVersion()));
    }
}
