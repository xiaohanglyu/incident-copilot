package dev.xiaohanglyu.incidentcopilot.mcp.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestResult;

/**
 * A connection as its managers see it. It never holds a secret: a secret header has a null
 * value, and credentials are left out.
 */
public record McpConnectionView(UUID id, UUID projectId, String name, String description, UUID templateId,
        String templateName, long templateVersionNumber, Long availableVersionNumber,
        McpAuthenticationType authenticationType, String url, String apiKeyHeaderName,
        List<McpConnectionHeader> headers, boolean enabled, McpTestResult testResult,
        McpTestFailureReason testFailureReason, String testFailureDescription, Instant testedAt, long version,
        Instant createdAt, Instant updatedAt) {

    public static McpConnectionView createFrom(McpConnection connection) {
        return new McpConnectionView(connection.id(), connection.projectId(), connection.name(),
                connection.description(), connection.template().templateId(), connection.template().name(),
                connection.template().versionNumber(), connection.availableVersionNumber(),
                connection.template().authenticationType(), connection.url(), connection.apiKeyHeaderName(),
                connection.headers(), connection.enabled(), connection.testResult(), connection.testFailureReason(),
                connection.testFailureDescription(), connection.testedAt(), connection.version(),
                connection.createdAt(), connection.updatedAt());
    }
}
