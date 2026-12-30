package dev.xiaohanglyu.incidentcopilot.tool.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

public final class ToolErrors {

    public static final String EXECUTION_STORAGE_UNAVAILABLE = "EXECUTION_STORAGE_UNAVAILABLE";

    private ToolErrors() {}

    public static ApiException denied() {
        return new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "You cannot run this tool here.");
    }

    public static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ARGUMENTS", "Check the tool inputs and try again.");
    }

    public static ApiException inactive() {
        return new ApiException(HttpStatus.CONFLICT, "INVESTIGATION_NOT_ACTIVE", "The investigation is not active.");
    }

    public static ApiException unavailable() {
        return new ApiException(HttpStatus.CONFLICT, "TOOL_UNAVAILABLE", "This tool is unavailable.");
    }

    public static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "TOOL_NOT_FOUND", "Tool not found.");
    }

    public static ApiException tooLarge() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "RESULT_TOO_LARGE", "The tool result is too large.");
    }

    public static ApiException timeout() {
        return new ApiException(HttpStatus.GATEWAY_TIMEOUT, "EXECUTION_TIMEOUT", "The tool timed out.");
    }

    public static ApiException storageUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, EXECUTION_STORAGE_UNAVAILABLE,
                "Tool execution storage is unavailable.");
    }

    public static ApiException failed() {
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "EXECUTION_FAILED", "The tool failed.");
    }
}
