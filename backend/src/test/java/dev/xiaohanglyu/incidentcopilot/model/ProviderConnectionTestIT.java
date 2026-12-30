package dev.xiaohanglyu.incidentcopilot.model;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider.Identity;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.location;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Provider connection tests over real sessions, against a stub provider that counts the
 * requests it gets, so a refused test can be shown to send none.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
@ExtendWith(OutputCaptureExtension.class)
class ProviderConnectionTestIT {

    private static final String KEY = "sk-synthetic-connection-test-it";
    private static final String KEYED_URL = "https://keyed.example.invalid/v1";
    private static final String REGISTRATION_ID = "enterprise";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final FakeOidcProvider oidc = FakeOidcProvider.start(REGISTRATION_ID);
    private static final AtomicInteger stubRequests = new AtomicInteger();
    private static final AtomicReference<String> stubAuthorization = new AtomicReference<>();
    private static final HttpServer stub = startStub();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        oidc.properties().forEach((name, value) -> registry.add(name, () -> value));
        // The provider list is bound from one source, so every entry is set here.
        provider(registry, 0, "stub", "OPENAI_COMPATIBLE", stubUrl());
        model(registry, 0, 0, "stub-listed", "listed.gguf");
        model(registry, 0, 1, "stub-missing", "missing.gguf");
        provider(registry, 1, "disabled", "OPENAI_COMPATIBLE", stubUrl());
        registry.add("incident-copilot.ai.providers[1].enabled", () -> "false");
        provider(registry, 2, "keyless", "OPENAI_COMPATIBLE", "https://keyless.example.invalid/v1");
        registry.add("incident-copilot.ai.providers[2].api-key", () -> "");
        provider(registry, 3, "other", "ANOTHER_PROTOCOL", "https://other.example.invalid/v1");
        provider(registry, 4, "keyed", "OPENAI_COMPATIBLE", KEYED_URL);
        registry.add("incident-copilot.ai.providers[4].api-key", () -> KEY);
    }

    private static void provider(DynamicPropertyRegistry registry, int index, String id, String type, String baseUrl) {
        String prefix = "incident-copilot.ai.providers[" + index + "].";
        registry.add(prefix + "id", () -> id);
        registry.add(prefix + "name", () -> id);
        registry.add(prefix + "type", () -> type);
        registry.add(prefix + "base-url", () -> baseUrl);
    }

    private static void model(DynamicPropertyRegistry registry, int provider, int index, String id, String name) {
        String prefix = "incident-copilot.ai.providers[" + provider + "].models[" + index + "].";
        registry.add(prefix + "id", () -> id);
        registry.add(prefix + "name", () -> name);
        registry.add(prefix + "display-name", () -> id);
        registry.add(prefix + "context-window", () -> "8192");
        registry.add(prefix + "max-output-tokens", () -> "1024");
        registry.add(prefix + "tokenizer", () -> "t");
    }

    @BeforeEach
    void resetStub() {
        stubRequests.set(0);
        stubAuthorization.set(null);
    }

    @AfterEach
    void resetOidc() {
        oidc.reset();
    }

    @AfterAll
    static void stopServers() {
        oidc.close();
        stub.stop(0);
    }

    @Test
    void reportsAReachableProviderAndWhichModelsItLists(CapturedOutput output) {
        Actor admin = signIn(true);

        HttpResponse<String> response = admin.test("stub");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode connectionTestResult = json(response);
        assertThat(List.copyOf(connectionTestResult.propertyNames()))
                .containsExactly("providerId", "outcome", "checkedAt", "durationMs", "models");
        assertThat(connectionTestResult.get("providerId").asString()).isEqualTo("stub");
        assertThat(connectionTestResult.get("outcome").asString()).isEqualTo("CONNECTED");
        assertThat(Instant.parse(connectionTestResult.get("checkedAt").asString()))
                .isBefore(Instant.now().plusSeconds(1));
        assertThat(connectionTestResult.get("durationMs").asLong()).isNotNegative();
        assertThat(connectionTestResult.get("models").toString()).isEqualTo(
                "[{\"modelId\":\"stub-listed\",\"listed\":true},{\"modelId\":\"stub-missing\",\"listed\":false}]");
        assertThat(response.headers().firstValue("Cache-Control")).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));

        assertThat(stubRequests).hasValue(1);
        assertThat(stubAuthorization).hasValue(null);
        assertThat(response.body()).doesNotContain(stubUrl());
        assertThat(output.getAll()).doesNotContain(stubUrl())
                .contains("Provider connection test: provider=stub outcome=CONNECTED");
    }

    @Test
    void reportsAProviderThatCannotBeReachedWithoutItsKeyOrAddress(CapturedOutput output) {
        HttpResponse<String> response = signIn(true).test("keyed");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode connectionTestResult = json(response);
        assertThat(connectionTestResult.get("outcome").asString()).isEqualTo("UNREACHABLE");
        assertThat(connectionTestResult.get("models").toString()).isEqualTo("[]");
        assertThat(response.body()).doesNotContain(KEY).doesNotContain("keyed.example.invalid");
        assertThat(output.getAll()).doesNotContain(KEY).doesNotContain("keyed.example.invalid")
                .contains("Provider connection test: provider=keyed outcome=UNREACHABLE");
    }

    @Test
    void neverChangesTheRegistrysAvailability() {
        Actor admin = signIn(true);
        String before = admin.browser().get("/api/v1/model-providers/stub").body();

        admin.test("stub");

        assertThat(admin.browser().get("/api/v1/model-providers/stub").body()).isEqualTo(before);
    }

    @Test
    void refusesWithoutASessionPermissionOrCsrfTokenAndSendsNothing() {
        assertError(new TestBrowser(port, REGISTRATION_ID).sendJson("POST", path("stub"), null), 401, "UNAUTHENTICATED");
        assertError(signIn(false).test("stub"), 403, "FORBIDDEN");
        assertError(signIn(false).test("unknown"), 403, "FORBIDDEN");
        assertError(signIn(true).browser().sendJson("POST", path("stub"), null), 403, "FORBIDDEN");

        assertThat(stubRequests).hasValue(0);
    }

    @Test
    void refusesProvidersThatCannotBeTestedAndSendsNothing() {
        Actor admin = signIn(true);

        assertError(admin.test("unknown"), 404, "MODEL_PROVIDER_NOT_FOUND");
        assertError(admin.test("disabled"), 409, "MODEL_PROVIDER_UNAVAILABLE");
        assertError(admin.test("keyless"), 409, "MODEL_PROVIDER_UNAVAILABLE");
        assertError(admin.test("other"), 409, "CONNECTION_TEST_NOT_SUPPORTED");

        assertThat(stubRequests).hasValue(0);
    }

    private Actor signIn(boolean isAdmin) {
        String suffix = UUID.randomUUID().toString();
        oidc.signInAs(new Identity("subject-" + suffix, "Tester " + suffix, "tester-" + suffix + "@example.com"));
        TestBrowser browser = new TestBrowser(port, REGISTRATION_ID);
        assertThat(location(browser.signInWithoutForm())).doesNotContain("sign-in-error");

        if (isAdmin) {
            UUID id = UUID.fromString(json(browser.get("/api/v1/me")).get("id").asString());
            jdbcClient.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'ADMIN')").param("id", id).update();
        }

        JsonNode csrf = json(browser.get("/api/v1/csrf"));
        return new Actor(browser, csrf.get("headerName").asString(), csrf.get("token").asString());
    }

    private record Actor(TestBrowser browser, String csrfHeader, String csrfToken) {

        HttpResponse<String> test(String providerId) {
            return browser.sendJson("POST", path(providerId), null, csrfHeader, csrfToken);
        }
    }

    private static String path(String providerId) {
        return "/api/v1/model-providers/" + providerId + "/connection-tests";
    }

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                stubRequests.incrementAndGet();
                stubAuthorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                byte[] body = "{\"object\":\"list\",\"data\":[{\"id\":\"listed.gguf\"}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String stubUrl() {
        return "http://127.0.0.1:" + stub.getAddress().getPort() + "/stub/v1";
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.uri() + " " + response.body()).isEqualTo(status);
        JsonNode error = json(response);
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(response.headers().firstValue("X-Request-ID")).hasValue(error.get("requestId").asString());
    }

    private static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
