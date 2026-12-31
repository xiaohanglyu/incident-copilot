package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestResult;

/**
 * A connection in the project's list.
 *
 * @param availableVersionNumber a newer template version it can be upgraded to, or null
 */
public record McpConnectionSummary(UUID id, String name, String templateName, long templateVersionNumber,
        Long availableVersionNumber, boolean enabled, McpTestResult testResult,
        McpTestFailureReason testFailureReason, String testFailureDescription, Instant testedAt) {

    public static McpConnectionSummary createFrom(McpConnection connection) {
        return new McpConnectionSummary(connection.id(), connection.name(), connection.template().name(),
                connection.template().versionNumber(), connection.availableVersionNumber(), connection.enabled(),
                connection.testResult(), connection.testFailureReason(), connection.testFailureDescription(),
                connection.testedAt());
    }
}
