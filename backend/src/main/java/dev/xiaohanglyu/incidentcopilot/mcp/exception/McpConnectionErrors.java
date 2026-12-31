package dev.xiaohanglyu.incidentcopilot.mcp.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import org.springframework.http.HttpStatus;

/**
 * The MCP connection failures of spec 015, with their status and code.
 */
public final class McpConnectionErrors {

    private McpConnectionErrors() {
    }

    /**
     * Also the answer for a deleted connection and one in another project.
     */
    public static ApiException connectionNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MCP_CONNECTION_NOT_FOUND", "MCP connection not found.");
    }

    public static ApiException connectionNameExists() {
        return new ApiException(HttpStatus.CONFLICT, "MCP_CONNECTION_NAME_ALREADY_EXISTS",
                "Another MCP connection in this project already uses this name.");
    }

    public static ApiException connectionVersionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "MCP_CONNECTION_VERSION_CONFLICT",
                "Someone else changed this connection. Reload it and try again.");
    }

    /**
     * The template version is not the latest one of an enabled template.
     */
    public static ApiException templateVersionUnavailable() {
        return new ApiException(HttpStatus.CONFLICT, "MCP_TEMPLATE_VERSION_UNAVAILABLE",
                "This template version is no longer available. Reload the available version and try again.");
    }

    public static ApiException connectionNotTested() {
        return new ApiException(HttpStatus.CONFLICT, "MCP_CONNECTION_NOT_TESTED",
                "Test the current settings successfully before you enable this connection.");
    }

    public static ApiException settingsChangedDuringTest() {
        return new ApiException(HttpStatus.CONFLICT, "MCP_CONNECTION_SETTINGS_CHANGED",
                "The settings changed during the test, so its result was discarded. Reload and test again.");
    }

    public static ApiException upgradeTestFailed(McpTestFailureReason reason) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "MCP_UPGRADE_TEST_FAILED",
                "The new settings failed their test, so nothing changed. " + reason.description());
    }
}
