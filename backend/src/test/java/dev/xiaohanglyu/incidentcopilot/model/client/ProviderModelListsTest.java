package dev.xiaohanglyu.incidentcopilot.model.client;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.xiaohanglyu.incidentcopilot.model.config.ConnectionTestProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConnectionOutcome;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Outcome mapping against a local stub server, one path per kind of answer.
 */
class ProviderModelListsTest {

    private static final String KEY = "sk-synthetic-connection-test-key";
    private static final Duration TIMEOUT = Duration.ofMillis(500);
    private static final String MODEL_LIST = "{\"object\":\"list\",\"data\":[{\"id\":\"listed.gguf\"},{\"id\":\"other\"}]}";

    private static final Map<String, String> authorizationByPath = new ConcurrentHashMap<>();
    private static HttpServer server;
    private static ProviderModelLists modelLists;

    @BeforeAll
    static void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", ProviderModelListsTest::answer);
        server.start();

        List<Provider> providers = new ArrayList<>();
        for (String name : List.of("ok", "keyless", "unauthorized", "forbidden", "failing", "redirecting", "huge",
                "not-a-list", "not-json", "bad-id", "slow", "slow-body", "trailing")) {
            String base = stubUrl(name) + (name.equals("trailing") ? "/" : "");
            String key = name.equals("keyless") ? null : KEY;
            providers.add(new Provider(name, name, "OPENAI_COMPATIBLE", base, key, true, List.of()));
        }
        providers.add(new Provider("refused", "refused", "OPENAI_COMPATIBLE",
                "http://127.0.0.1:" + closedPort() + "/v1", null, true, List.of()));

        modelLists = new ProviderModelLists(new ModelProperties(providers), new ConnectionTestProperties(TIMEOUT),
                JsonMapper.builder().build());
    }

    @AfterAll
    static void stopStub() {
        modelLists.close();
        server.stop(0);
    }

    @Test
    void readsTheModelNamesOfAProviderThatAnswers() {
        ProviderAnswer answer = modelLists.fetch("ok");

        assertThat(answer.outcome()).isEqualTo(ConnectionOutcome.CONNECTED);
        assertThat(answer.modelNames()).containsExactlyInAnyOrder("listed.gguf", "other");
        assertThat(answer.failure()).isNull();
    }

    @Test
    void sendsTheConfiguredKeyAndNoneForAKeylessProvider() {
        modelLists.fetch("ok");
        modelLists.fetch("keyless");

        assertThat(authorizationByPath.get("/ok/v1/models")).isEqualTo("Bearer " + KEY);
        assertThat(authorizationByPath.get("/keyless/v1/models")).isEqualTo("none");
    }

    @Test
    void treatsATrailingSlashInTheBaseUrlAsTheSameEndpoint() {
        assertThat(modelLists.fetch("trailing").outcome()).isEqualTo(ConnectionOutcome.CONNECTED);
        assertThat(ProviderModelLists.modelsUri("http://host/v1/").toString()).isEqualTo("http://host/v1/models");
    }

    @Test
    void reportsARefusedKeyAsAuthenticationFailed() {
        assertThat(modelLists.fetch("unauthorized").outcome()).isEqualTo(ConnectionOutcome.AUTHENTICATION_FAILED);
        assertThat(modelLists.fetch("forbidden").outcome()).isEqualTo(ConnectionOutcome.AUTHENTICATION_FAILED);
    }

    @Test
    void reportsAnyOtherAnswerAsAProviderError() {
        for (String name : List.of("failing", "redirecting", "huge", "not-a-list", "not-json", "bad-id")) {
            ProviderAnswer answer = modelLists.fetch(name);

            assertThat(answer.outcome()).as(name).isEqualTo(ConnectionOutcome.PROVIDER_ERROR);
            assertThat(answer.modelNames()).as(name).isEmpty();
        }
    }

    @Test
    void reportsARefusedConnectionAsUnreachable() {
        assertThat(modelLists.fetch("refused").outcome()).isEqualTo(ConnectionOutcome.UNREACHABLE);
    }

    @Test
    void givesUpOnASlowProviderWithinTheTimeout() {
        for (String name : List.of("slow", "slow-body")) {
            long started = System.nanoTime();

            ProviderAnswer answer = modelLists.fetch(name);

            assertThat(answer.outcome()).as(name).isEqualTo(ConnectionOutcome.TIMEOUT);
            assertThat(Duration.ofNanos(System.nanoTime() - started)).as(name)
                    .isLessThan(TIMEOUT.plusSeconds(1));
        }
    }

    @Test
    void describesAFailureWithoutTheAddressOrTheKey() {
        for (String name : List.of("refused", "failing", "huge", "slow")) {
            String failure = modelLists.fetch(name).failure();

            assertThat(failure).as(name).isNotBlank().doesNotContain("127.0.0.1").doesNotContain(KEY);
        }
    }

    private static void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        authorizationByPath.put(path, exchange.getRequestHeaders().getOrDefault("Authorization", List.of("none")).get(0));
        String name = path.split("/")[1];

        switch (name) {
            case "unauthorized" -> send(exchange, 401, "{}");
            case "forbidden" -> send(exchange, 403, "{}");
            case "failing" -> send(exchange, 500, "{}");
            case "redirecting" -> {
                exchange.getResponseHeaders().add("Location", stubUrl("ok") + "/models");
                send(exchange, 302, "");
            }
            case "huge" -> send(exchange, 200, "{\"data\":[],\"pad\":\"" + "x".repeat(ProviderModelLists.MAX_BODY_BYTES)
                    + "\"}");
            case "not-a-list" -> send(exchange, 200, "{\"object\":\"list\"}");
            case "not-json" -> send(exchange, 200, "<html>hello</html>");
            case "bad-id" -> send(exchange, 200, "{\"data\":[{\"id\":7}]}");
            case "slow" -> {
                pause(3000);
                send(exchange, 200, MODEL_LIST);
            }
            case "slow-body" -> {
                exchange.sendResponseHeaders(200, 0);
                pause(3000);
                exchange.close();
            }
            default -> send(exchange, 200, MODEL_LIST);
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        } catch (IOException ignored) {
            // The client hung up on an oversized or slow answer.
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static String stubUrl(String name) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + name + "/v1";
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
