package dev.xiaohanglyu.incidentcopilot.mcp.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/**
 * The MCP template failures of spec 015, with their status and code.
 */
public final class McpTemplateErrors {

    private McpTemplateErrors() {
    }

    /**
     * Also the answer for a deleted template.
     */
    public static ApiException createTemplateNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MCP_TEMPLATE_NOT_FOUND", "MCP template not found.");
    }

    public static ApiException createNameExists() {
        return new ApiException(HttpStatus.CONFLICT, "MCP_TEMPLATE_NAME_ALREADY_EXISTS",
                "Another MCP template already uses this name.");
    }

    public static ApiException createVersionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "MCP_TEMPLATE_VERSION_CONFLICT",
                "Someone else saved a newer version of this template. Reload it and try again.");
    }
}
