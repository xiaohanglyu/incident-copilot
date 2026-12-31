package dev.xiaohanglyu.incidentcopilot.mcp.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import dev.xiaohanglyu.incidentcopilot.mcp.client.McpConnectionAttempt;
import dev.xiaohanglyu.incidentcopilot.mcp.client.McpServerClient;
import dev.xiaohanglyu.incidentcopilot.mcp.client.McpServerClientFactory;
import dev.xiaohanglyu.incidentcopilot.mcp.config.McpConnectionTestProperties;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionSecrets;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestOutcome;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.Answer;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.Garbage;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.HangUp;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.Held;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.RpcError;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What a connection test sends, which failures it tries again, and when it gives up,
 * against a real HTTP server.
 */
class McpConnectionTesterTest {

    private static final McpConnectionSecrets NO_SECRETS = new McpConnectionSecrets(null, null, null, null, Map.of());

    private final FakeMcpServer server = FakeMcpServer.start();
    private final McpConnectionTester connectionTester = createTester(Duration.ofSeconds(10), true);

    @AfterEach
    void stopServer() {
        server.close();
    }

    @Test
    void initializesASessionAndRequestsTheToolList() {
        assertThat(connectionTester.test(createSettings()).isSuccessful()).isTrue();

        assertThat(server.methods()).containsExactly("initialize", "notifications/initialized", "tools/list");
    }

    @Test
    void keepsThePathAndQueryOfTheUrl() {
        connectionTester.test(new McpServerSettings(server.url() + "/x/repos?mode=a%20b",
                McpAuthenticationType.NONE, null, List.of(), NO_SECRETS));

        assertThat(server.messages()).isNotEmpty()
                .allSatisfy(message -> assertThat(message.path()).isEqualTo("/mcp/x/repos?mode=a%20b"));
    }

    @Test
    void sendsABearerTokenAndEveryHeaderWithEachMessage() {
        connectionTester.test(new McpServerSettings(server.url(), McpAuthenticationType.BEARER_TOKEN, null,
                List.of(new McpConnectionHeader("X-Org", "main", false), new McpConnectionHeader("X-Extra", null, true)),
                new McpConnectionSecrets("token-1", null, null, null, Map.of("x-extra", "hidden-1"))));

        assertThat(server.messages()).hasSize(3).allSatisfy(message -> {
            assertThat(message.headers().get("Authorization")).containsExactly("Bearer token-1");
            assertThat(message.headers().get("X-Org")).containsExactly("main");
            assertThat(message.headers().get("X-Extra")).containsExactly("hidden-1");
        });
    }

    @Test
    void sendsAnApiKeyInItsHeader() {
        connectionTester.test(new McpServerSettings(server.url(), McpAuthenticationType.API_KEY, "X-Api-Key",
                List.of(), new McpConnectionSecrets(null, "key-1", null, null, Map.of())));

        assertThat(server.messages().getFirst().headers().get("X-Api-Key")).containsExactly("key-1");
    }

    @Test
    void sendsAUsernameAndPasswordAsBasicAuthentication() {
        connectionTester.test(new McpServerSettings(server.url(), McpAuthenticationType.BASIC, null, List.of(),
                new McpConnectionSecrets(null, null, "ann", "p:w", Map.of())));

        assertThat(server.messages().getFirst().headers().get("Authorization")).containsExactly("Basic YW5uOnA6dw==");
    }

    @Test
    void succeedsOnTheThirdAttemptAfterTwoTemporaryFailures() {
        server.queueStatus(503);
        server.queueStatus(503);

        assertThat(connectionTester.test(createSettings()).isSuccessful()).isTrue();
        assertThat(server.attemptCount()).isEqualTo(3);
    }

    @ParameterizedTest
    @CsvSource({"429, RATE_LIMITED", "502, SERVER_ERROR", "503, SERVER_ERROR", "504, SERVER_ERROR"})
    void givesUpAfterTwoRetriesOfATemporaryFailure(int status, McpTestFailureReason reason) {
        for (int attempt = 0; attempt < 4; attempt++) {
            server.queueStatus(status);
        }

        assertFailed(connectionTester.test(createSettings()), reason);
        assertThat(server.attemptCount()).isEqualTo(3);
    }

    @ParameterizedTest
    @CsvSource({"401, AUTHENTICATION_FAILED", "403, AUTHENTICATION_FAILED", "400, PROTOCOL_ERROR",
            "404, PROTOCOL_ERROR", "500, SERVER_ERROR"})
    void neverRetriesAFinalStatus(int status, McpTestFailureReason reason) {
        server.queueStatus(status);

        assertFailed(connectionTester.test(createSettings()), reason);
        assertThat(server.attemptCount()).isEqualTo(1);
    }

    @Test
    void neverRetriesAProtocolError() {
        for (Answer answer : List.<Answer>of(new RpcError(), new Garbage())) {
            server.reset();
            server.queueAnswers(answer);

            assertFailed(connectionTester.test(createSettings()), McpTestFailureReason.PROTOCOL_ERROR);
            assertThat(server.attemptCount()).isEqualTo(1);
        }
    }

    @Test
    void reportsAFailedToolList() {
        Held passes = new Held(new CountDownLatch(1), new CountDownLatch(0));
        server.queueAnswers(passes, new Status(202, Map.of()), new RpcError());

        assertFailed(connectionTester.test(createSettings()), McpTestFailureReason.PROTOCOL_ERROR);
        assertThat(server.methods()).endsWith("tools/list");
    }

    @Test
    void retriesADroppedConnection() {
        // The JDK client itself may repeat a request whose connection closed, so only the outcome is certain.
        server.queueAnswers(new HangUp());

        assertThat(connectionTester.test(createSettings()).isSuccessful()).isTrue();
    }

    @Test
    void reportsAServerThatRefusesConnections() {
        server.close();

        assertFailed(connectionTester.test(createSettings()), McpTestFailureReason.UNREACHABLE);
    }

    @Test
    void sendsNothingFurtherWhenTheRequestedWaitOutlastsTheDeadline() {
        server.queueAnswers(new Status(429, Map.of("Retry-After", "30")));
        long started = System.nanoTime();

        assertFailed(connectionTester.test(createSettings()), McpTestFailureReason.RATE_LIMITED);

        assertThat(server.attemptCount()).isEqualTo(1);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void waitsAsLongAsTheServerAsks() {
        server.queueAnswers(new Status(429, Map.of("Retry-After", "1")));
        long started = System.nanoTime();

        assertThat(connectionTester.test(createSettings()).isSuccessful()).isTrue();

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isGreaterThanOrEqualTo(Duration.ofSeconds(1));
        assertThat(server.attemptCount()).isEqualTo(2);
    }

    @Test
    void stopsWhenTheDeadlineExpires() {
        CountDownLatch release = new CountDownLatch(1);
        server.queueAnswers(new Held(new CountDownLatch(1), release));
        long started = System.nanoTime();

        try {
            assertFailed(createTester(Duration.ofMillis(500), true).test(createSettings()),
                    McpTestFailureReason.TIMEOUT);
        } finally {
            release.countDown();
        }

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4));
        assertThat(server.attemptCount()).isEqualTo(1);
    }

    @Test
    void givesUpWhenItsThreadIsInterruptedWhileWaiting() {
        McpServerClient serverClient = mock(McpServerClient.class);
        when(serverClient.attemptConnection(any(), any())).thenAnswer(invocation -> {
            Thread.currentThread().interrupt();
            return new McpConnectionAttempt(McpTestFailureReason.UNREACHABLE, true, Duration.ZERO);
        });

        McpTestOutcome outcome = new McpConnectionTester(serverClient, createProperties(Duration.ofSeconds(10)))
                .test(createSettings());

        // Also clears the flag, so that it does not reach the next test.
        assertThat(Thread.interrupted()).isTrue();
        assertFailed(outcome, McpTestFailureReason.TIMEOUT);
        verify(serverClient).attemptConnection(any(), any());
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 307, 308})
    void neverFollowsARedirectWithCredentials(int status) {
        try (FakeMcpServer otherServer = FakeMcpServer.start()) {
            server.queueAnswers(new Status(status, Map.of("Location", otherServer.url())));

            assertFailed(connectionTester.test(createSettings()), McpTestFailureReason.PROTOCOL_ERROR);

            assertThat(otherServer.messages()).isEmpty();
        }
    }

    @Test
    void contactsNoPrivateDestinationUnlessAllowed() {
        assertFailed(createTester(Duration.ofSeconds(10), false).test(createSettings()),
                McpTestFailureReason.DESTINATION_NOT_ALLOWED);

        assertThat(server.messages()).isEmpty();
    }

    private McpServerSettings createSettings() {
        return new McpServerSettings(server.url(), McpAuthenticationType.NONE, null, List.of(), NO_SECRETS);
    }

    private static McpConnectionTester createTester(Duration timeout, boolean allowPrivateDestinations) {
        McpConnectionTestProperties properties = createProperties(timeout);
        return new McpConnectionTester(McpServerClientFactory.create(properties, allowPrivateDestinations), properties);
    }

    private static McpConnectionTestProperties createProperties(Duration timeout) {
        return new McpConnectionTestProperties(timeout, Duration.ofSeconds(1), 2, Duration.ofMillis(10));
    }

    private static void assertFailed(McpTestOutcome outcome, McpTestFailureReason reason) {
        assertThat(outcome.failureReason()).isEqualTo(reason);
    }
}
