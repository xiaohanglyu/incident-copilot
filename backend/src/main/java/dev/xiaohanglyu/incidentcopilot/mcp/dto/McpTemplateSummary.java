package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplate;

/**
 * A template in the list, described by its latest version.
 */
public record McpTemplateSummary(UUID id, String name, String description, long versionNumber,
        McpAuthenticationType authenticationType, boolean enabled, Instant createdAt, Instant updatedAt) {

    public static McpTemplateSummary createFrom(McpTemplate template) {
        return new McpTemplateSummary(template.id(), template.name(), template.latestVersion().description(),
                template.latestVersion().versionNumber(), template.latestVersion().authenticationType(),
                template.enabled(), template.createdAt(), template.updatedAt());
    }
}
