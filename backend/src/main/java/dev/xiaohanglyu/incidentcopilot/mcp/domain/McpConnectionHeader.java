package dev.xiaohanglyu.incidentcopilot.mcp.domain;

/**
 * A request header of a connection.
 *
 * @param value always null for a secret header, whose value is stored encrypted
 */
public record McpConnectionHeader(String name, String value, boolean isSecret) {
}
