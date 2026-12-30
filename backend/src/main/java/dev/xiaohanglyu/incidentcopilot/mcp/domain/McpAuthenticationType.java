package dev.xiaohanglyu.incidentcopilot.mcp.domain;

/**
 * Which credentials a project supplies. The template itself never holds any.
 */
public enum McpAuthenticationType {

    NONE,

    BEARER_TOKEN,

    /**
     * A header name and its secret value.
     */
    API_KEY,

    BASIC
}
