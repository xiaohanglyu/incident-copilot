package dev.xiaohanglyu.incidentcopilot.mcp.domain;

import java.util.List;
import java.util.UUID;

/**
 * The template version a connection was configured from, whatever happened to the template since.
 *
 * @param headers the headers that version suggested
 */
public record McpPinnedTemplate(UUID templateId, String name, long versionNumber,
        McpAuthenticationType authenticationType, List<McpHeaderDefinition> headers) {
}
