package dev.xiaohanglyu.incidentcopilot.mcp.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A connection that has not been deleted.
 *
 * @param availableVersionNumber a newer template version it can be upgraded to, or null
 * @param description null when none was given
 * @param apiKeyHeaderName null unless the template asks for an API key
 * @param encryptedCredentials every secret of the connection, encrypted
 * @param configurationRevision raised whenever the settings a test depends on change
 * @param testedRevision the configuration the latest test used, or null
 * @param testFailureReason null unless the latest test failed
 * @param testedAt when the latest test started, or null when untested
 * @param version raised by every save, to refuse one based on older settings
 */
public record McpConnection(UUID id, UUID projectId, McpPinnedTemplate template, Long availableVersionNumber,
        String name, String description, String url, String apiKeyHeaderName, List<McpConnectionHeader> headers,
        byte[] encryptedCredentials, long configurationRevision, boolean enabled, Long testedRevision,
        McpTestResult testResult, McpTestFailureReason testFailureReason, Instant testedAt, long version,
        Instant createdAt, Instant updatedAt) {

    /**
     * Whether the latest test covered the current settings and succeeded.
     */
    public boolean isTestedSuccessfully() {
        return testResult == McpTestResult.SUCCESS && testedRevision != null
                && testedRevision == configurationRevision;
    }

    /**
     * Null unless the latest test failed.
     */
    public String testFailureDescription() {
        return testFailureReason == null ? null : testFailureReason.description();
    }
}
