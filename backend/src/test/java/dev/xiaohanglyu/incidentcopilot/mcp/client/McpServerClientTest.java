package dev.xiaohanglyu.incidentcopilot.mcp.client;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.mcp.config.McpConnectionTestProperties;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionSecrets;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class McpServerClientTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final McpConnectionTestProperties PROPERTIES = new McpConnectionTestProperties(TIMEOUT,
            Duration.ofSeconds(1), 0, Duration.ofMillis(10));

    private final FakeMcpServer server = FakeMcpServer.start();

    @AfterEach
    void stopServer() {
        server.close();
    }

    @Test
    void readsARetryAfterInSeconds() {
        assertThat(attemptWithRetryAfter("30").retryAfter()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void readsARetryAfterDate() {
        String inOneMinute = DateTimeFormatter.RFC_1123_DATE_TIME
                .format(Instant.now().plusSeconds(60).atOffset(ZoneOffset.UTC));

        assertThat(attemptWithRetryAfter(inOneMinute).retryAfter())
                .isBetween(Duration.ofSeconds(50), Duration.ofSeconds(60));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-5", "soon", "99999999999999999999", "Wed, 30 Dec 2020 09:59:00 GMT"})
    void ignoresARetryAfterThatIsPastOrNotValid(String value) {
        assertThat(attemptWithRetryAfter(value).retryAfter()).isZero();
    }

    @Test
    void checksTheDestinationAgainBeforeEachRequest() throws Exception {
        McpDestinationValidator destinationValidator = mock(McpDestinationValidator.class);
        when(destinationValidator.isAllowed(any())).thenReturn(true, false);

        McpConnectionAttempt attempt = new McpServerClient(destinationValidator, PROPERTIES)
                .attemptConnection(createSettings(server.url()), TIMEOUT);

        assertThat(attempt.failureReason()).isEqualTo(McpTestFailureReason.DESTINATION_NOT_ALLOWED);
        assertThat(attempt.isRetryable()).isFalse();
        assertThat(server.methods()).containsExactly("initialize");
    }

    @Test
    void retriesAHostThatCannotBeResolved() {
        McpConnectionAttempt attempt = McpServerClientFactory.create(PROPERTIES, false)
                .attemptConnection(createSettings("https://mcp.example.invalid/mcp"), TIMEOUT);

        assertThat(attempt.failureReason()).isEqualTo(McpTestFailureReason.UNREACHABLE);
        assertThat(attempt.isRetryable()).isTrue();
    }

    @Test
    void neverRetriesAFailedTlsHandshake() {
        // The server speaks plain HTTP, so the handshake cannot succeed.
        McpConnectionAttempt attempt = attemptConnection(server.url().replace("http://", "https://"));

        assertThat(attempt.failureReason()).isEqualTo(McpTestFailureReason.UNREACHABLE);
        assertThat(attempt.isRetryable()).isFalse();
    }

    private McpConnectionAttempt attemptWithRetryAfter(String value) {
        server.queueAnswers(new Status(429, Map.of("Retry-After", value)));

        return attemptConnection(server.url());
    }

    private static McpConnectionAttempt attemptConnection(String url) {
        return McpServerClientFactory.create(PROPERTIES, true).attemptConnection(createSettings(url), TIMEOUT);
    }

    private static McpServerSettings createSettings(String url) {
        return new McpServerSettings(url, McpAuthenticationType.NONE, null, List.of(),
                new McpConnectionSecrets(null, null, null, null, Map.of()));
    }
}
