package dev.xiaohanglyu.incidentcopilot.mcp.client;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.SSLException;

import dev.xiaohanglyu.incidentcopilot.mcp.client.ResponseRecordingHttpClient.FailedPost;
import dev.xiaohanglyu.incidentcopilot.mcp.config.McpConnectionTestProperties;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import io.modelcontextprotocol.client.McpAsyncClient;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpTransportException;
import org.springframework.stereotype.Component;
import reactor.core.Exceptions;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Talks to MCP servers over Streamable HTTP. It follows no redirect, so credentials go
 * only to the configured destination, and nothing it returns repeats what a server said.
 */
@Component
public class McpServerClient {

    private static final String CLIENT_NAME = "incident-copilot";
    private static final String CLIENT_VERSION = "1.0.0";
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final Duration MAX_CLOSE_DURATION = Duration.ofSeconds(1);

    private final McpDestinationValidator destinationValidator;
    private final Duration connectTimeout;

    McpServerClient(McpDestinationValidator destinationValidator, McpConnectionTestProperties properties) {
        this.destinationValidator = destinationValidator;
        this.connectTimeout = properties.connectTimeout();
    }

    /**
     * Initializes one MCP session and requests the tool list, once and within the timeout.
     */
    public McpConnectionAttempt attemptConnection(McpServerSettings settings, Duration timeout) {
        Instant deadline = Instant.now().plus(timeout);
        URI uri = URI.create(settings.url());

        try (HttpClient networkClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(connectTimeout).build()) {
            ResponseRecordingHttpClient httpClient = new ResponseRecordingHttpClient(networkClient);
            McpAsyncClient mcpClient = createMcpClient(uri, settings, httpClient, timeout);

            try {
                mcpClient.initialize()
                        .then(Mono.defer(() -> mcpClient.listTools((String) null)))
                        .timeout(timeout)
                        .block();
                return McpConnectionAttempt.success();
            } catch (RuntimeException exception) {
                return classifyFailure(Exceptions.unwrap(exception), httpClient);
            } finally {
                closeSession(mcpClient, Duration.between(Instant.now(), deadline));
                // Before the implicit close, which would wait for a stream the server keeps open.
                networkClient.shutdownNow();
            }
        }
    }

    // The lookup may block, so it runs on a thread the deadline does not have to wait for.
    private Mono<Void> requireAllowedDestination(URI uri) {
        return Mono.fromCallable(() -> {
            if (!destinationValidator.isAllowed(uri)) {
                throw new DestinationNotAllowedException();
            }
            return true;
        }).subscribeOn(Schedulers.boundedElastic()).then();
    }

    private McpAsyncClient createMcpClient(URI uri, McpServerSettings settings,
            ResponseRecordingHttpClient httpClient, Duration timeout) {
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();

        HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport
                .builder(uri.getScheme() + "://" + uri.getRawAuthority())
                .endpoint(path + query)
                .clientBuilder(new ResponseRecordingHttpClient.PreparedBuilder(httpClient))
                .requestBuilder(createRequestBuilder(settings))
                .asyncHttpRequestCustomizer((request, method, endpoint, body, context) ->
                        requireAllowedDestination(endpoint).thenReturn(request))
                .maxResponseSize(MAX_RESPONSE_BYTES)
                .build();

        return McpClient.async(transport)
                .clientInfo(McpSchema.Implementation.builder(CLIENT_NAME, CLIENT_VERSION).build())
                .requestTimeout(timeout)
                .initializationTimeout(timeout)
                .build();
    }

    private static HttpRequest.Builder createRequestBuilder(McpServerSettings settings) {
        HttpRequest.Builder request = HttpRequest.newBuilder();
        for (McpConnectionHeader header : settings.headers()) {
            request.setHeader(header.name(),
                    header.isSecret() ? settings.secrets().headerValue(header.name()) : header.value());
        }

        switch (settings.authenticationType()) {
            case NONE -> {
            }
            case BEARER_TOKEN -> request.setHeader("Authorization", "Bearer " + settings.secrets().bearerToken());
            case API_KEY -> request.setHeader(settings.apiKeyHeaderName(), settings.secrets().apiKey());
            case BASIC -> {
                String userAndPassword = settings.secrets().username() + ":" + settings.secrets().password();
                request.setHeader("Authorization", "Basic "
                        + Base64.getEncoder().encodeToString(userAndPassword.getBytes(StandardCharsets.UTF_8)));
            }
        }
        return request;
    }

    // Ends the server's session as a courtesy. Its failure changes nothing about the attempt.
    private static void closeSession(McpAsyncClient mcpClient, Duration remaining) {
        Duration timeout = remaining.compareTo(MAX_CLOSE_DURATION) < 0 ? remaining : MAX_CLOSE_DURATION;

        if (timeout.isPositive()) {
            mcpClient.closeGracefully().timeout(timeout).onErrorComplete().block();
        }
    }

    private static McpConnectionAttempt classifyFailure(Throwable failure, ResponseRecordingHttpClient httpClient) {
        if (hasCause(failure, DestinationNotAllowedException.class)) {
            return McpConnectionAttempt.failure(McpTestFailureReason.DESTINATION_NOT_ALLOWED);
        }

        if (httpClient.findFailedPost().isPresent()) {
            FailedPost failedPost = httpClient.findFailedPost().get();
            return failedPost.networkError() == null ? classifyStatus(failedPost)
                    : classifyNetworkError(failedPost.networkError());
        }

        if (hasCause(failure, TimeoutException.class)) {
            return McpConnectionAttempt.failure(McpTestFailureReason.TIMEOUT);
        }

        // The SDK wraps an answer it cannot read in a transport exception, whose cause is
        // an IOException as well. Without that wrapper, the network failed.
        if (hasCause(failure, IOException.class) && !hasCause(failure, McpTransportException.class)) {
            return McpConnectionAttempt.temporaryFailure(McpTestFailureReason.UNREACHABLE, Duration.ZERO);
        }
        return McpConnectionAttempt.failure(McpTestFailureReason.PROTOCOL_ERROR);
    }

    private static McpConnectionAttempt classifyStatus(FailedPost failedPost) {
        int status = failedPost.statusCode();

        return switch (status) {
            case 401, 403 -> McpConnectionAttempt.failure(McpTestFailureReason.AUTHENTICATION_FAILED);
            case 429 -> McpConnectionAttempt.temporaryFailure(McpTestFailureReason.RATE_LIMITED,
                    parseRetryAfter(failedPost.headers()));
            case 502, 503, 504 -> McpConnectionAttempt.temporaryFailure(McpTestFailureReason.SERVER_ERROR,
                    Duration.ZERO);
            default -> McpConnectionAttempt.failure(
                    status >= 500 ? McpTestFailureReason.SERVER_ERROR : McpTestFailureReason.PROTOCOL_ERROR);
        };
    }

    // A failed TLS handshake is a matter of configuration, so trying again does not help.
    private static McpConnectionAttempt classifyNetworkError(Throwable networkError) {
        return hasCause(networkError, SSLException.class)
                ? McpConnectionAttempt.failure(McpTestFailureReason.UNREACHABLE)
                : McpConnectionAttempt.temporaryFailure(McpTestFailureReason.UNREACHABLE, Duration.ZERO);
    }

    // The header holds seconds or a date (RFC 9110). Zero when it is missing, past, or not valid.
    private static Duration parseRetryAfter(HttpHeaders headers) {
        String value = headers.firstValue("Retry-After").orElse("").strip();

        if (value.matches("\\d{1,9}")) {
            return Duration.ofSeconds(Long.parseLong(value));
        }

        try {
            Duration wait = Duration.between(Instant.now(),
                    ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
            return wait.isNegative() ? Duration.ZERO : wait;
        } catch (DateTimeException exception) {
            return Duration.ZERO;
        }
    }

    private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }

    private static final class DestinationNotAllowedException extends RuntimeException {
    }
}
