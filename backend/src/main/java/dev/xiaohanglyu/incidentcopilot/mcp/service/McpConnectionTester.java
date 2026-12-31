package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import dev.xiaohanglyu.incidentcopilot.mcp.client.McpConnectionAttempt;
import dev.xiaohanglyu.incidentcopilot.mcp.client.McpServerClient;
import dev.xiaohanglyu.incidentcopilot.mcp.config.McpConnectionTestProperties;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Tests server settings, trying again after temporary failures within one deadline. The
 * loop is written out because a wait depends on the server's last answer and on the time
 * left, which Spring's RetryTemplate does not pass to its back-off. Stores nothing.
 */
@Component
class McpConnectionTester {

    private static final Logger log = LoggerFactory.getLogger(McpConnectionTester.class);

    private final McpServerClient serverClient;
    private final McpConnectionTestProperties properties;

    McpConnectionTester(McpServerClient serverClient, McpConnectionTestProperties properties) {
        this.serverClient = serverClient;
        this.properties = properties;
    }

    McpTestOutcome test(McpServerSettings settings) {
        long started = System.nanoTime();
        Duration retryDelay = properties.initialRetryDelay();
        int attemptCount = 0;

        while (true) {
            attemptCount++;
            McpConnectionAttempt attempt = serverClient.attemptConnection(settings, remainingSince(started));

            if (attempt.isSuccessful()) {
                return logOutcome(new McpTestOutcome(null), attemptCount, started);
            }

            Duration wait = retryDelay.compareTo(attempt.retryAfter()) >= 0 ? retryDelay : attempt.retryAfter();
            boolean canRetry = attempt.isRetryable() && attemptCount <= properties.maxRetries()
                    && wait.compareTo(remainingSince(started)) < 0;

            if (!canRetry) {
                return logOutcome(new McpTestOutcome(attempt.failureReason()), attemptCount, started);
            }

            try {
                Thread.sleep(wait);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return logOutcome(new McpTestOutcome(McpTestFailureReason.TIMEOUT), attemptCount, started);
            }
            retryDelay = retryDelay.multipliedBy(2);
        }
    }

    private Duration remainingSince(long started) {
        Duration remaining = properties.timeout().minusNanos(System.nanoTime() - started);
        return remaining.isPositive() ? remaining : Duration.ofMillis(1);
    }

    private static McpTestOutcome logOutcome(McpTestOutcome outcome, int attemptCount, long started) {
        long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        if (outcome.isSuccessful()) {
            log.info("MCP server tested: result={} attemptCount={} durationMs={}", outcome.result(), attemptCount,
                    durationMs);
            return outcome;
        }
        log.warn("MCP server tested: result={} failureReason={} attemptCount={} durationMs={}", outcome.result(),
                outcome.failureReason(), attemptCount, durationMs);
        return outcome;
    }
}
