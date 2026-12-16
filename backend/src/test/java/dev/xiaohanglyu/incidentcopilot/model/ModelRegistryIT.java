package dev.xiaohanglyu.incidentcopilot.model;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider.Identity;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
 * The model registry API over real sessions. The configured hosts under
 * {@code .invalid} never resolve, so a passing run also shows that reading the registry
 * contacts no provider.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "incident-copilot.ai.providers[0].id=zeta",
        "incident-copilot.ai.providers[0].name=Zeta",
        "incident-copilot.ai.providers[0].type=OPENAI_COMPATIBLE",
        "incident-copilot.ai.providers[0].base-url=https://zeta.example.invalid/v1",
        "incident-copilot.ai.providers[0].api-key=" + ModelRegistryIT.SYNTHETIC_KEY,
        "incident-copilot.ai.providers[0].models[0].id=zeta-chat",
        "incident-copilot.ai.providers[0].models[0].name=shared-chat",
        "incident-copilot.ai.providers[0].models[0].display-name=Zeta Chat",
        "incident-copilot.ai.providers[0].models[0].context-window=131072",
        "incident-copilot.ai.providers[0].models[0].max-output-tokens=8192",
        "incident-copilot.ai.providers[0].models[0].tokenizer=zeta-tokenizer",
        "incident-copilot.ai.providers[0].models[1].id=zeta-old",
        "incident-copilot.ai.providers[0].models[1].name=old-chat",
        "incident-copilot.ai.providers[0].models[1].display-name=Zeta Old",
        "incident-copilot.ai.providers[0].models[1].context-window=4096",
        "incident-copilot.ai.providers[0].models[1].max-output-tokens=4096",
        "incident-copilot.ai.providers[0].models[1].tokenizer=zeta-tokenizer",
        "incident-copilot.ai.providers[0].models[1].enabled=false",
        "incident-copilot.ai.providers[1].id=alpha",
        "incident-copilot.ai.providers[1].name=Alpha without a key",
        "incident-copilot.ai.providers[1].type=OPENAI_COMPATIBLE",
        "incident-copilot.ai.providers[1].base-url=https://alpha.example.invalid/v1",
        "incident-copilot.ai.providers[1].api-key=${UNSET_MODEL_API_KEY_FOR_IT:}",
        "incident-copilot.ai.providers[1].models[0].id=alpha-chat",
        "incident-copilot.ai.providers[1].models[0].name=shared-chat",
        "incident-copilot.ai.providers[1].models[0].display-name=Alpha Chat",
        "incident-copilot.ai.providers[1].models[0].context-window=32768",
        "incident-copilot.ai.providers[1].models[0].max-output-tokens=2048",
        "incident-copilot.ai.providers[1].models[0].tokenizer=alpha-tokenizer",
        "incident-copilot.ai.providers[2].id=local",
        "incident-copilot.ai.providers[2].name=Local",
        "incident-copilot.ai.providers[2].type=OPENAI_COMPATIBLE",
        "incident-copilot.ai.providers[2].base-url=http://local.example.invalid:11434/v1",
        "incident-copilot.ai.providers[2].enabled=false" })
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
@ExtendWith(OutputCaptureExtension.class)
class ModelRegistryIT {

    static final String SYNTHETIC_KEY = "sk-synthetic-model-registry-it";

    private static final String REGISTRATION_ID = "enterprise";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final FakeOidcProvider provider = FakeOidcProvider.start(REGISTRATION_ID);
    private static final List<String> ROUTES = List.of("/api/v1/model-providers", "/api/v1/model-providers/zeta",
            "/api/v1/model-providers/unknown", "/api/v1/models", "/api/v1/models/zeta-chat", "/api/v1/models/unknown",
            "/api/v1/models?providerId=zeta");

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    @DynamicPropertySource
    static void providerProperties(DynamicPropertyRegistry registry) {
        provider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @AfterEach
    void resetProvider() {
        provider.reset();
    }

    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    @Test
    void answersEveryRouteWith401WithoutASession() {
        TestBrowser anonymous = new TestBrowser(port, REGISTRATION_ID);

        for (String route : ROUTES) {
            assertError(anonymous.get(route), 401, "UNAUTHENTICATED");
        }
    }

    @Test
    void refusesEveryRouteToANonAdminWithoutRevealingWhichIdsExist() {
        TestBrowser user = signIn(false);

        for (String route : ROUTES) {
            assertError(user.get(route), 403, "FORBIDDEN");
        }

        assertThat(user.get("/api/v1/me").statusCode()).isEqualTo(200);
    }

    @Test
    void listsProvidersSortedByIdWithTheirCredentialStatus() {
        HttpResponse<String> response = signIn(true).get("/api/v1/model-providers");

        assertThat(response.statusCode()).isEqualTo(200);
        assertNoStore(response);

        JsonNode page = json(response);
        assertThat(page.get("totalElements").asLong()).isEqualTo(3);
        assertThat(page.get("page").asInt()).isZero();
        assertThat(page.get("size").asInt()).isEqualTo(10);

        JsonNode content = page.get("content");
        assertThat(ids(content)).containsExactly("alpha", "local", "zeta");
        assertProvider(content.get(0), "alpha", true, "MISSING", false);
        assertProvider(content.get(1), "local", false, "NOT_REQUIRED", false);
        assertProvider(content.get(2), "zeta", true, "CONFIGURED", true);
    }

    @Test
    void returnsProviderDetailsWithExactlyTheDocumentedFields() {
        JsonNode zeta = json(signIn(true).get("/api/v1/model-providers/zeta"));

        assertThat(fieldNames(zeta)).containsExactlyInAnyOrder("id", "name", "type", "enabled", "credentialStatus",
                "available");
        assertThat(zeta.get("name").asString()).isEqualTo("Zeta");
        assertThat(zeta.get("type").asString()).isEqualTo("OPENAI_COMPATIBLE");
    }

    @Test
    void listsModelsWithTheSameNameAtDifferentProvidersUnderDistinctIds() {
        JsonNode content = json(signIn(true).get("/api/v1/models")).get("content");

        assertThat(ids(content)).containsExactly("alpha-chat", "zeta-chat", "zeta-old");

        assertThat(content.get(0).get("name").asString()).isEqualTo("shared-chat");
        assertThat(content.get(1).get("name").asString()).isEqualTo("shared-chat");
        assertThat(content.get(0).get("contextWindow").asInt()).isEqualTo(32768);
        assertThat(content.get(1).get("contextWindow").asInt()).isEqualTo(131072);

        assertThat(content.get(0).get("available").asBoolean()).as("provider key missing").isFalse();
        assertThat(content.get(1).get("available").asBoolean()).isTrue();
        assertThat(content.get(2).get("enabled").asBoolean()).isFalse();
        assertThat(content.get(2).get("available").asBoolean()).isFalse();
    }

    @Test
    void returnsModelDetailsWithExactlyTheDocumentedFields() {
        JsonNode model = json(signIn(true).get("/api/v1/models/zeta-chat"));

        assertThat(fieldNames(model)).containsExactlyInAnyOrder("id", "providerId", "name", "displayName",
                "contextWindow", "maxOutputTokens", "tokenizer", "enabled", "available");
        assertThat(model.get("providerId").asString()).isEqualTo("zeta");
        assertThat(model.get("displayName").asString()).isEqualTo("Zeta Chat");
        assertThat(model.get("maxOutputTokens").asInt()).isEqualTo(8192);
        assertThat(model.get("tokenizer").asString()).isEqualTo("zeta-tokenizer");
    }

    @Test
    void filtersModelsByProviderBeforePaging() {
        TestBrowser admin = signIn(true);

        JsonNode second = json(admin.get("/api/v1/models?providerId=zeta&size=1&page=1"));
        assertThat(ids(second.get("content"))).containsExactly("zeta-old");
        assertThat(second.get("totalElements").asLong()).isEqualTo(2);
        assertThat(second.get("totalPages").asInt()).isEqualTo(2);

        JsonNode none = json(admin.get("/api/v1/models?providerId=local"));
        assertThat(none.get("content").size()).isZero();
        assertThat(none.get("totalElements").asLong()).isZero();

        JsonNode beyond = json(admin.get("/api/v1/models?page=5&size=100"));
        assertThat(beyond.get("content").size()).isZero();
        assertThat(beyond.get("totalElements").asLong()).isEqualTo(3);
    }

    @Test
    void rejectsInvalidPaginationWith400() {
        TestBrowser admin = signIn(true);

        for (String route : List.of("/api/v1/models?size=101", "/api/v1/models?size=0", "/api/v1/models?page=-1",
                "/api/v1/models?page=x", "/api/v1/models?providerId=", "/api/v1/models?sort=id",
                "/api/v1/model-providers?size=101", "/api/v1/model-providers?providerId=zeta")) {
            assertError(admin.get(route), 400, "INVALID_REQUEST");
        }
    }

    @Test
    void answersUnknownIdsWith404() {
        TestBrowser admin = signIn(true);

        assertError(admin.get("/api/v1/model-providers/unknown"), 404, "MODEL_PROVIDER_NOT_FOUND");
        assertError(admin.get("/api/v1/models/unknown"), 404, "MODEL_NOT_FOUND");
    }

    @Test
    void neverShowsTheKeyInResponsesOrLogs(CapturedOutput output) {
        TestBrowser admin = signIn(true);

        for (String route : ROUTES) {
            HttpResponse<String> response = admin.get(route);
            assertThat(response.body()).as(route).doesNotContain(SYNTHETIC_KEY, "zeta.example.invalid", "api-key",
                    "apiKey", "UNSET_MODEL_API_KEY_FOR_IT");
            assertThat(response.headers().map().toString()).doesNotContain(SYNTHETIC_KEY);
        }

        assertThat(output.getAll()).doesNotContain(SYNTHETIC_KEY);
    }

    private TestBrowser signIn(boolean isAdmin) {
        String suffix = UUID.randomUUID().toString();
        provider.signInAs(new Identity("subject-" + suffix, "Model " + suffix, "model-" + suffix + "@example.com"));
        TestBrowser browser = new TestBrowser(port, REGISTRATION_ID);
        assertThat(location(browser.signInWithoutForm())).doesNotContain("sign-in-error");

        if (isAdmin) {
            UUID id = UUID.fromString(json(browser.get("/api/v1/me")).get("id").asString());
            jdbcClient.sql("INSERT INTO user_roles (user_id, role_code) VALUES (:id, 'ADMIN')").param("id", id).update();
        }

        return browser;
    }

    private static void assertProvider(JsonNode provider, String id, boolean enabled, String credentialStatus,
            boolean available) {
        assertThat(provider.get("id").asString()).isEqualTo(id);
        assertThat(provider.get("enabled").asBoolean()).as(id + " enabled").isEqualTo(enabled);
        assertThat(provider.get("credentialStatus").asString()).as(id + " credentials").isEqualTo(credentialStatus);
        assertThat(provider.get("available").asBoolean()).as(id + " available").isEqualTo(available);
    }

    private static List<String> ids(JsonNode content) {
        return content.valueStream().map(node -> node.get("id").asString()).toList();
    }

    private static List<String> fieldNames(JsonNode node) {
        return List.copyOf(node.propertyNames());
    }

    private static void assertError(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).as(response.uri() + " " + response.body()).isEqualTo(status);
        JsonNode error = json(response);
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(response.headers().firstValue("X-Request-ID")).hasValue(error.get("requestId").asString());
    }

    private static void assertNoStore(HttpResponse<String> response) {
        assertThat(response.headers().firstValue("Cache-Control")).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));
    }

    private static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
