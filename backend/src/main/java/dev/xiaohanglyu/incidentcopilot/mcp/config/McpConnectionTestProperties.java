package dev.xiaohanglyu.incidentcopilot.mcp.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How a connection is tested, by hand and during an upgrade.
 *
 * @param timeout the deadline for one whole test, its retries and waits included
 * @param connectTimeout how long one attempt waits for a network connection
 * @param maxRetries how many attempts may follow the first one
 * @param initialRetryDelay the wait before the first retry; it doubles before each further one
 */
@ConfigurationProperties("incident-copilot.mcp.connection-test")
public record McpConnectionTestProperties(@DefaultValue("10s") Duration timeout,
        @DefaultValue("3s") Duration connectTimeout, @DefaultValue("2") int maxRetries,
        @DefaultValue("1s") Duration initialRetryDelay) {

    public McpConnectionTestProperties {
        requirePositive(timeout, "timeout");
        requirePositive(connectTimeout, "connect-timeout");
        requirePositive(initialRetryDelay, "initial-retry-delay");

        if (maxRetries < 0) {
            throw new IllegalArgumentException(
                    "incident-copilot.mcp.connection-test.max-retries must not be negative");
        }
    }

    private static void requirePositive(Duration duration, String property) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(
                    "incident-copilot.mcp.connection-test." + property + " must be a positive duration");
        }
    }
}
