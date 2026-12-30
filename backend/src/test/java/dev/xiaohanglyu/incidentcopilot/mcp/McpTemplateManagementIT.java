package dev.xiaohanglyu.incidentcopilot.mcp;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.REGISTRATION_ID;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Global MCP templates over real sessions and a real database.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class McpTemplateManagementIT {

    private static final String TEMPLATES = "/api/v1/mcp-templates";
    private static final FakeOidcProvider identityProvider = FakeOidcProvider.start(REGISTRATION_ID);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    private Team team;
    private Actor admin;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void createUsers() {
        team = new IncidentTestUsers(port, identityProvider, jdbcClient).team();
        admin = team.admin();
    }

    @AfterEach
    void resetProvider() {
        identityProvider.reset();
    }

    @AfterAll
    static void stopProvider() {
        identityProvider.close();
    }

    @Test
    void editsTheSeededGitHubTemplateAndKeepsItsOriginalVersion() {
        UUID github = jdbcClient.sql("""
                SELECT t.id FROM mcp_template t JOIN mcp_template_version v ON v.template_id = t.id
                WHERE v.version_number = 1 AND v.created_by IS NULL
                """).query(UUID.class).single();
        JsonNode before = json(admin.get(buildPath(github)));
        long latest = before.get("latestVersion").get("versionNumber").asLong();

        HttpResponse<String> saved = admin.put(buildPath(github), """
                {"versionNumber": %d, "name": "GitHub", "description": "Edited", "authenticationType": "BEARER_TOKEN",
                 "defaultUrl": "https://api.githubcopilot.com/mcp/x/repos/readonly",
                 "headers": [{"name": "X-MCP-Toolsets", "defaultValue": "repos", "isSecret": false}]}
                """.formatted(latest));

        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        assertThat(json(saved).get("latestVersion").get("versionNumber").asLong()).isEqualTo(latest + 1);
        assertThat(json(saved).get("enabled").asBoolean()).isEqualTo(before.get("enabled").asBoolean());

        JsonNode versions = json(admin.get(buildPath(github) + "/versions?size=100")).get("content");
        assertThat(versions.get(0).get("description").asString()).isEqualTo("Edited");
        assertThat(versions.get(0).get("createdBy").get("id").asString()).isEqualTo(admin.id().toString());
        JsonNode original = versions.get(versions.size() - 1);
        assertThat(original.get("versionNumber").asLong()).isEqualTo(1);
        assertThat(original.get("defaultUrl").asString()).isEqualTo("https://api.githubcopilot.com/mcp/readonly");
        assertThat(original.get("authenticationType").asString()).isEqualTo("BEARER_TOKEN");
        assertThat(original.get("transport").asString()).isEqualTo("STREAMABLE_HTTP");
        assertThat(original.get("headers")).isEmpty();
        assertThat(original.get("createdBy").isNull()).isTrue();
    }

    @Test
    void createsAnEnabledTemplateAtVersionOneAndReadsItBack() {
        String name = createUniqueName();

        HttpResponse<String> created = admin.post(TEMPLATES, """
                {"name": "%s", "description": "Dashboards", "defaultUrl": "https://mcp.example.com",
                 "authenticationType": "API_KEY",
                 "headers": [{"name": "X-Org", "defaultValue": "main", "isSecret": false},
                             {"name": "X-Extra", "isSecret": true}]}
                """.formatted(name));

        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode template = json(created);
        assertThat(TestBrowser.location(created)).endsWith(buildPath(readId(template)));
        assertThat(template.get("name").asString()).isEqualTo(name);
        assertThat(template.get("enabled").asBoolean()).isTrue();
        JsonNode version = template.get("latestVersion");
        assertThat(version.get("versionNumber").asLong()).isEqualTo(1);
        assertThat(version.get("headers").toString()).isEqualTo("""
                [{"name":"X-Org","defaultValue":"main","isSecret":false},\
                {"name":"X-Extra","defaultValue":null,"isSecret":true}]""");
        assertThat(json(admin.get(buildPath(readId(template))))).isEqualTo(template);
    }

    @Test
    void listsTemplatesByNameInPages() {
        createTemplate(createUniqueName());
        createTemplate(createUniqueName());

        JsonNode firstPage = json(admin.get(TEMPLATES + "?size=1"));
        JsonNode all = json(admin.get(TEMPLATES + "?size=100"));

        assertThat(firstPage.get("content")).hasSize(1);
        assertThat(firstPage.get("totalElements").asInt()).isEqualTo(all.get("content").size());
        assertThat(all.get("content").valueStream().map(template -> template.get("name").asString()).toList())
                .isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
        assertThat(List.copyOf(all.get("content").get(0).propertyNames())).containsExactlyInAnyOrder("id", "name",
                "description", "versionNumber", "authenticationType", "enabled", "createdAt", "updatedAt");
        assertError(admin.get(TEMPLATES + "?size=101"), 400, "INVALID_REQUEST");
        assertError(admin.get(TEMPLATES + "?name=x"), 400, "INVALID_REQUEST");
    }

    @Test
    void preservesTheEnabledStateAcrossEditsAndAppendsNothingWhenItChanges() {
        String name = createUniqueName();
        UUID template = createTemplate(name);

        JsonNode disabled = json(admin.patch(buildPath(template) + "/enabled", "{\"enabled\": false}"));
        assertThat(disabled.get("enabled").asBoolean()).isFalse();
        assertThat(disabled.get("latestVersion").get("versionNumber").asLong()).isEqualTo(1);

        JsonNode edited = json(admin.put(buildPath(template), buildEdit(1, name)));
        assertThat(edited.get("enabled").asBoolean()).isFalse();
        assertThat(edited.get("latestVersion").get("versionNumber").asLong()).isEqualTo(2);

        JsonNode enabled = json(admin.patch(buildPath(template) + "/enabled", "{\"enabled\": true}"));
        assertThat(enabled.get("enabled").asBoolean()).isTrue();
        assertThat(enabled.get("latestVersion").get("versionNumber").asLong()).isEqualTo(2);
    }

    @Test
    void keepsOnlyOneOfTwoEditsOfTheSameVersion() {
        String name = createUniqueName();
        UUID template = createTemplate(name);
        Actor otherAdmin = new IncidentTestUsers(port, identityProvider, jdbcClient).team().admin();

        CompletableFuture<HttpResponse<String>> first = CompletableFuture
                .supplyAsync(() -> admin.put(buildPath(template), buildEdit(1, name)));
        CompletableFuture<HttpResponse<String>> second = CompletableFuture
                .supplyAsync(() -> otherAdmin.put(buildPath(template), buildEdit(1, name)));

        List<HttpResponse<String>> responses = List.of(first.join(), second.join());
        assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
        assertThat(responses).filteredOn(response -> response.statusCode() == 409).first()
                .satisfies(response -> assertError(response, 409, "MCP_TEMPLATE_VERSION_CONFLICT"));
        assertThat(json(admin.get(buildPath(template) + "/versions")).get("totalElements").asLong()).isEqualTo(2);
    }

    @Test
    void refusesATakenNameWhateverItsCaseUntilTheTemplateIsDeleted() {
        String name = createUniqueName();
        UUID template = createTemplate(name);
        String otherName = createUniqueName();
        UUID other = createTemplate(otherName);

        assertError(admin.post(TEMPLATES, buildInput(name.toUpperCase())), 409, "MCP_TEMPLATE_NAME_ALREADY_EXISTS");
        assertError(admin.put(buildPath(other), buildEdit(1, name)), 409, "MCP_TEMPLATE_NAME_ALREADY_EXISTS");
        JsonNode unchanged = json(admin.get(buildPath(other)));
        assertThat(unchanged.get("name").asString()).isEqualTo(otherName);
        assertThat(unchanged.get("latestVersion").get("versionNumber").asLong()).isEqualTo(1);

        assertThat(admin.delete(buildPath(template)).statusCode()).isEqualTo(204);
        assertThat(admin.post(TEMPLATES, buildInput(name)).statusCode()).isEqualTo(201);
    }

    @Test
    void hidesADeletedTemplateAndRetainsItsVersions() {
        String name = createUniqueName();
        UUID template = createTemplate(name);
        admin.put(buildPath(template), buildEdit(1, name));

        HttpResponse<String> deleted = admin.delete(buildPath(template));

        assertThat(deleted.statusCode()).isEqualTo(204);
        assertError(admin.get(buildPath(template)), 404, "MCP_TEMPLATE_NOT_FOUND");
        assertError(admin.get(buildPath(template) + "/versions"), 404, "MCP_TEMPLATE_NOT_FOUND");
        assertError(admin.put(buildPath(template), buildEdit(2, name)), 404, "MCP_TEMPLATE_NOT_FOUND");
        assertError(admin.patch(buildPath(template) + "/enabled", "{\"enabled\": true}"),
                404, "MCP_TEMPLATE_NOT_FOUND");
        assertError(admin.delete(buildPath(template)), 404, "MCP_TEMPLATE_NOT_FOUND");
        assertThat(admin.get(TEMPLATES + "?size=100").body()).doesNotContain(template.toString());
        assertThat(jdbcClient.sql("""
                SELECT count(*) FROM mcp_template t JOIN mcp_template_version v ON v.template_id = t.id
                WHERE t.id = :id AND t.deleted_at IS NOT NULL
                """).param("id", template).query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void rejectsASecretDefaultWithoutStoringOrRepeatingIt() {
        String name = createUniqueName();

        HttpResponse<String> response = admin.post(TEMPLATES, """
                {"name": "%s", "authenticationType": "NONE",
                 "headers": [{"name": "X-Key", "defaultValue": "hunter2", "isSecret": true}]}
                """.formatted(name));

        assertError(response, 400, "INVALID_REQUEST");
        assertThat(response.body()).doesNotContain("hunter2");
        assertThat(jdbcClient.sql("SELECT count(*) FROM mcp_template WHERE name = :name").param("name", name)
                .query(Long.class).single()).isZero();
    }

    @Test
    void refusesEveryOperationToAnyoneButAnAdmin() {
        String name = createUniqueName();
        UUID template = createTemplate(name);

        for (Actor actor : List.of(team.owner(), team.onCall(), team.stakeholder())) {
            assertError(actor.get(TEMPLATES), 403, "FORBIDDEN");
            assertError(actor.get(buildPath(template)), 403, "FORBIDDEN");
            assertError(actor.get(buildPath(UUID.randomUUID())), 403, "FORBIDDEN");
            assertError(actor.get(buildPath(template) + "/versions"), 403, "FORBIDDEN");
            assertError(actor.post(TEMPLATES, buildInput(createUniqueName())), 403, "FORBIDDEN");
            assertError(actor.put(buildPath(template), buildEdit(1, name)), 403, "FORBIDDEN");
            assertError(actor.patch(buildPath(template) + "/enabled", "{\"enabled\": false}"), 403, "FORBIDDEN");
            assertError(actor.delete(buildPath(template)), 403, "FORBIDDEN");
        }

        JsonNode unchanged = json(admin.get(buildPath(template)));
        assertThat(unchanged.get("enabled").asBoolean()).isTrue();
        assertThat(unchanged.get("latestVersion").get("versionNumber").asLong()).isEqualTo(1);
    }

    @Test
    void needsASession() {
        assertError(new TestBrowser(port, REGISTRATION_ID).get(TEMPLATES), 401, "UNAUTHENTICATED");
    }

    private UUID createTemplate(String name) {
        HttpResponse<String> created = admin.post(TEMPLATES, buildInput(name));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return readId(json(created));
    }

    private static UUID readId(JsonNode template) {
        return UUID.fromString(template.get("id").asString());
    }

    private static String buildInput(String name) {
        return "{\"name\": \"" + name + "\", \"authenticationType\": \"NONE\"}";
    }

    private static String buildEdit(long versionNumber, String name) {
        return "{\"versionNumber\": " + versionNumber + ", \"name\": \"" + name
                + "\", \"authenticationType\": \"BASIC\"}";
    }

    private static String buildPath(UUID templateId) {
        return TEMPLATES + "/" + templateId;
    }

    private static String createUniqueName() {
        return "Template " + UUID.randomUUID();
    }
}
