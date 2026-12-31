package dev.xiaohanglyu.incidentcopilot.mcp.client;

import java.time.Duration;

import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;

/**
 * How one attempt to reach an MCP server ended.
 *
 * @param failureReason null when it succeeded
 * @param isRetryable whether another attempt may succeed
 * @param retryAfter how long the server asked to wait, or zero
 */
public record McpConnectionAttempt(McpTestFailureReason failureReason, boolean isRetryable, Duration retryAfter) {

    static McpConnectionAttempt success() {
        return new McpConnectionAttempt(null, false, Duration.ZERO);
    }

    static McpConnectionAttempt failure(McpTestFailureReason reason) {
        return new McpConnectionAttempt(reason, false, Duration.ZERO);
    }

    static McpConnectionAttempt temporaryFailure(McpTestFailureReason reason, Duration retryAfter) {
        return new McpConnectionAttempt(reason, true, retryAfter);
    }

    public boolean isSuccessful() {
        return failureReason == null;
    }
}
