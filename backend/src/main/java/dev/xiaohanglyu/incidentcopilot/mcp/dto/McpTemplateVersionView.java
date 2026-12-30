package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.time.Instant;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpHeaderDefinition;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplateVersion;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTransport;

/**
 * One version of a template's settings.
 *
 * @param createdBy null for a version that came with the application
 */
public record McpTemplateVersionView(long versionNumber, String description, McpTransport transport,
        String defaultUrl, McpAuthenticationType authenticationType, List<McpHeaderDefinition> headers,
        UserReference createdBy, Instant createdAt) {

    public static McpTemplateVersionView createFrom(McpTemplateVersion version) {
        return new McpTemplateVersionView(version.versionNumber(), version.description(), version.transport(),
                version.defaultUrl(), version.authenticationType(), version.headers(), version.createdBy(),
                version.createdAt());
    }
}
