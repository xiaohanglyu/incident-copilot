package dev.xiaohanglyu.incidentcopilot.mcp.domain;

/**
 * A request header a template suggests to projects.
 *
 * @param defaultValue the value a project starts with, or null; always null for a secret
 */
public record McpHeaderDefinition(String name, String defaultValue, boolean isSecret) {
}
