package dev.xiaohanglyu.incidentcopilot.mcp.domain;

import java.util.List;

/**
 * Exactly what a request to an MCP server depends on. Two equal settings need only one test.
 *
 * @param apiKeyHeaderName null unless the authentication type is {@code API_KEY}
 */
public record McpServerSettings(String url, McpAuthenticationType authenticationType, String apiKeyHeaderName,
        List<McpConnectionHeader> headers, McpConnectionSecrets secrets) {
}
