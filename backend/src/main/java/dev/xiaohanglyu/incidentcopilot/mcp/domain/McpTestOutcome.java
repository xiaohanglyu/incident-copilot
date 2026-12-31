package dev.xiaohanglyu.incidentcopilot.mcp.domain;

/**
 * The final result of one connection test, after any retries.
 *
 * @param failureReason null when the test succeeded
 */
public record McpTestOutcome(McpTestFailureReason failureReason) {

    public boolean isSuccessful() {
        return failureReason == null;
    }

    public McpTestResult result() {
        return isSuccessful() ? McpTestResult.SUCCESS : McpTestResult.FAILED;
    }
}
