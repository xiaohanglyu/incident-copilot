package dev.xiaohanglyu.incidentcopilot.mcp.domain;

import java.time.Instant;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;

/**
 * One immutable version of a template's settings.
 *
 * @param description null when none was given
 * @param defaultUrl the server URL a project starts with, or null
 * @param createdBy null for a version that came with the application
 */
public record McpTemplateVersion(long versionNumber, String description, McpTransport transport, String defaultUrl,
        McpAuthenticationType authenticationType, List<McpHeaderDefinition> headers, UserReference createdBy,
        Instant createdAt) {
}
