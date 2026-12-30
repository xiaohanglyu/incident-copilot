package dev.xiaohanglyu.incidentcopilot.model.client;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

import dev.xiaohanglyu.incidentcopilot.model.config.ConnectionTestProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConnectionOutcome;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelProvider;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks a provider for its model list, {@code GET {base-url}/models}, to see whether the
 * backend can reach it. Sends no prompt.
 *
 * <p>It follows no redirect and reads at most {@link #MAX_BODY_BYTES}. Its threads are
 * named without the address, and nothing it returns holds the URL, the key or the body.
 */
@Component
public class ProviderModelLists {

    static final int MAX_BODY_BYTES = 1024 * 1024;

    private final Map<String, ModelProperties.Provider> providersById;
    private final ConnectionTestProperties connectionTest;
    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;

    public ProviderModelLists(ModelProperties properties, ConnectionTestProperties connectionTest,
            JsonMapper jsonMapper) {
        this.providersById = properties.providers().stream()
                .collect(Collectors.toUnmodifiableMap(ModelProperties.Provider::id, Function.identity()));
        this.connectionTest = connectionTest;
        this.jsonMapper = jsonMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectionTest.timeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .executor(Executors.newThreadPerTaskExecutor(
                        Thread.ofVirtual().name("provider-connection-test-", 0).factory()))
                .build();
    }

    /**
     * Whether the backend knows how to ask this provider for its models.
     */
    public boolean isSupported(ModelProvider provider) {
        return ProviderChatModels.OPENAI_COMPATIBLE.equals(provider.type());
    }

    /**
     * Asks the provider for its models, within the connection test timeout.
     */
    public ProviderAnswer fetch(String providerId) {
        ModelProperties.Provider provider = providersById.get(providerId);

        if (provider == null) {
            throw new IllegalArgumentException("Unknown provider " + providerId);
        }

        HttpRequest.Builder request = HttpRequest.newBuilder(modelsUri(provider.baseUrl()))
                .timeout(connectionTest.timeout())
                .header("Accept", "application/json")
                .GET();

        if (provider.hasDeclaredApiKey()) {
            request.header("Authorization", "Bearer " + provider.apiKey());
        }

        CompletableFuture<HttpResponse<byte[]>> call = httpClient.sendAsync(request.build(),
                responseInfo -> new LimitedBody(MAX_BODY_BYTES));
        try {
            return answer(call.get(connectionTest.timeout().toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException exception) {
            call.cancel(true);
            return ProviderAnswer.failed(ConnectionOutcome.TIMEOUT, "deadline");
        } catch (ExecutionException exception) {
            return failed(exception.getCause());
        } catch (InterruptedException exception) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            return ProviderAnswer.failed(ConnectionOutcome.TIMEOUT, "interrupted");
        }
    }

    @PreDestroy
    void close() {
        httpClient.shutdownNow();
    }

    static URI modelsUri(String baseUrl) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return URI.create(base + "/models");
    }

    private ProviderAnswer answer(HttpResponse<byte[]> response) {
        int status = response.statusCode();

        if (status == 401 || status == 403) {
            return ProviderAnswer.failed(ConnectionOutcome.AUTHENTICATION_FAILED, "HTTP " + status);
        }

        if (status < 200 || status > 299) {
            return ProviderAnswer.failed(ConnectionOutcome.PROVIDER_ERROR, "HTTP " + status);
        }

        Set<String> names = modelNames(response.body());

        if (names == null) {
            return ProviderAnswer.failed(ConnectionOutcome.PROVIDER_ERROR, "not a model list");
        }
        return ProviderAnswer.connected(names);
    }

    // The id of each entry in {"data": [...]}, or null if the body is not that.
    private Set<String> modelNames(byte[] body) {
        JsonNode modelEntries;
        try {
            modelEntries = jsonMapper.readTree(body).get("data");
        } catch (JacksonException exception) {
            return null;
        }

        if (modelEntries == null || !modelEntries.isArray()) {
            return null;
        }

        Set<String> names = new HashSet<>();
        for (JsonNode model : modelEntries) {
            JsonNode id = model.get("id");

            if (id == null || !id.isString()) {
                return null;
            }
            names.add(id.asString());
        }
        return names;
    }

    private static ProviderAnswer failed(Throwable cause) {
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }

        String failure = cause.getClass().getSimpleName();

        if (cause instanceof HttpTimeoutException) {
            return ProviderAnswer.failed(ConnectionOutcome.TIMEOUT, failure);
        }

        if (cause instanceof LimitedBody.BodyTooLargeException) {
            return ProviderAnswer.failed(ConnectionOutcome.PROVIDER_ERROR, "body too large");
        }

        if (cause instanceof IOException) {
            return ProviderAnswer.failed(ConnectionOutcome.UNREACHABLE, failure);
        }
        return ProviderAnswer.failed(ConnectionOutcome.PROVIDER_ERROR, failure);
    }
}
