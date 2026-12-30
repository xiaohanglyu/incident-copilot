package dev.xiaohanglyu.incidentcopilot.mcp.domain;

/** Which credentials a project supplies. The template itself never holds any. */
public enum McpAuthenticationType {

    /** No credentials. */
    NONE,

    /** A token. */
    BEARER_TOKEN,

    /** A header name and its secret value. */
    API_KEY,

    /** A username and password. */
    BASIC
}
