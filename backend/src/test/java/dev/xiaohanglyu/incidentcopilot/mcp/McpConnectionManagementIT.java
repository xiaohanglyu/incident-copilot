package dev.xiaohanglyu.incidentcopilot.mcp;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.Held;
import dev.xiaohanglyu.incidentcopilot.support.FakeMcpServer.Status;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.LogCapture;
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
 * Project MCP connections over real sessions and a real database, against a fake MCP server.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class McpConnectionManagementIT {

    private static final String TEMPLATES = "/api/v1/mcp-templates";
    private static final String TOKEN = "synthetic-token-3f81";
    private static final String HEADER_SECRET = "synthetic-header-secret-92bd";
    private static final FakeOidcProvider identityProvider = FakeOidcProvider.start(REGISTRATION_ID);
    private static final FakeMcpServer server = FakeMcpServer.start();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    private Team team;
    private Actor admin;
    private Actor owner;
    private UUID template;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void createUsersAndTemplate() {
        team = new IncidentTestUsers(port, identityProvider, jdbcClient).team();
        admin = team.admin();
        owner = team.owner();
        template = createTemplate("BEARER_TOKEN");
    }

    @AfterEach
    void resetServers() {
        identityProvider.reset();
        server.reset();
    }

    @AfterAll
    static void stopServers() {
        identityProvider.close();
        server.close();
    }

    @Test
    void createsADisabledUntestedConnectionWithoutContactingTheServer() {
        HttpResponse<String> created = owner.post(connections(), buildNewConnection("GitHub", server.url()));

        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode connection = json(created);
        assertThat(TestBrowser.location(created)).endsWith(pathOf(connection));
        assertThat(connection.get("enabled").asBoolean()).isFalse();
        assertThat(connection.get("testResult").asString()).isEqualTo("UNTESTED");
        assertThat(connection.get("templateVersionNumber").asLong()).isEqualTo(1);
        assertThat(connection.get("availableVersionNumber").isNull()).isTrue();
        assertThat(json(owner.get(pathOf(connection)))).isEqualTo(connection);
        assertThat(server.messages()).isEmpty();
    }

    @Test
    void neverReturnsLogsOrStoresASecretInPlainText() {
        try (LogCapture logs = LogCapture.begin()) {
            JsonNode connection = createConnection("GitHub");
            server.queueStatus(500);
            HttpResponse<String> failed = owner.post(pathOf(connection) + "/test", "{}");
            HttpResponse<String> passed = owner.post(pathOf(connection) + "/test", "{}");

            for (String text : List.of(connection.toString(), failed.body(), passed.body(),
                    owner.get(connections()).body(), logs.text())) {
                assertThat(text).doesNotContain(TOKEN, HEADER_SECRET, FakeMcpServer.SERVER_SECRET_DETAIL);
            }
            assertThat(findHeader(connection, "X-Secret").get("value").isNull()).isTrue();

            String row = jdbcClient.sql("""
                    SELECT to_jsonb(c)::text || encode(encrypted_credentials, 'escape') FROM mcp_connection c
                    WHERE id = :id
                    """).param("id", idOf(connection)).query(String.class).single();
            assertThat(row).doesNotContain(TOKEN, HEADER_SECRET);
        }
        assertThat(server.messages().getLast().headers().getFirst("Authorization")).isEqualTo("Bearer " + TOKEN);
        assertThat(server.messages().getLast().headers().getFirst("X-Secret")).isEqualTo(HEADER_SECRET);
    }

    @Test
    void offersOnlyTheLatestVersionOfEnabledTemplates() {
        UUID disabled = createTemplate("NONE");
        admin.patch(TEMPLATES + "/" + disabled + "/enabled", "{\"enabled\": false}");
        saveTemplateVersion(1, "BEARER_TOKEN", "[]");

        String available = owner.get(projectPath("/mcp-templates?size=100")).body();
        assertThat(available).contains(template.toString()).doesNotContain(disabled.toString());

        assertError(owner.post(connections(), buildNewConnection("Old version", server.url())), 409,
                "MCP_TEMPLATE_VERSION_UNAVAILABLE");
        assertError(owner.post(connections(), buildNewConnection(disabled, 1, "Disabled", server.url())), 409,
                "MCP_TEMPLATE_VERSION_UNAVAILABLE");
        assertThat(owner.post(connections(), buildNewConnection(template, 2, "Latest", server.url())).statusCode())
                .isEqualTo(201);
    }

    @Test
    void savesAnUnreachableEndpointButRefusesToEnableIt() {
        JsonNode connection = createConnection("Unreachable", "http://127.0.0.1:1/mcp");

        assertError(enable(connection), 409, "MCP_CONNECTION_NOT_TESTED");
        JsonNode tested = json(owner.post(pathOf(connection) + "/test", "{}"));

        assertThat(tested.get("testResult").asString()).isEqualTo("FAILED");
        assertThat(tested.get("testFailureReason").asString()).isEqualTo("UNREACHABLE");
        assertError(enable(connection), 409, "MCP_CONNECTION_NOT_TESTED");
    }

    @Test
    void enablesAConnectionAfterASuccessfulTestAndKeepsItThroughARename() {
        JsonNode connection = createEnabledConnection("Before");

        JsonNode renamed = saveEdit(connection, "After", server.url(), "[" + HEADERS_KEPT + "]", null);

        assertThat(renamed.get("name").asString()).isEqualTo("After");
        assertThat(renamed.get("enabled").asBoolean()).isTrue();
        assertThat(renamed.get("testResult").asString()).isEqualTo("SUCCESS");
    }

    @Test
    void blocksActivationAfterAnyChangeToTheUrlCredentialsOrHeaders() {
        String credentials = "{\"bearerToken\": \"another-token\"}";
        String allHeaders = "[" + HEADERS + "]";
        List<Edit> edits = List.of(new Edit(server.url() + "/other", allHeaders, credentials),
                new Edit(server.url(), "[" + HEADERS_KEPT + "]", credentials), new Edit(server.url(), "[]", null));

        for (Edit edit : edits) {
            JsonNode connection = createEnabledConnection("Edited " + UUID.randomUUID());
            JsonNode saved = saveEdit(connection, connection.get("name").asString(), edit.url(), edit.headers(),
                    edit.credentials());

            assertThat(saved.get("enabled").asBoolean()).isFalse();
            assertThat(saved.get("testResult").asString()).isEqualTo("UNTESTED");
            assertThat(saved.get("testedAt").isNull()).isTrue();
            assertError(enable(saved), 409, "MCP_CONNECTION_NOT_TESTED");

            assertThat(owner.post(pathOf(saved) + "/test", "{}").statusCode()).isEqualTo(200);
            assertThat(enable(saved).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void neverSendsStoredSecretsToAChangedUrl() {
        JsonNode connection = createConnection("Moved");

        try (FakeMcpServer otherServer = FakeMcpServer.start()) {
            assertError(owner.put(pathOf(connection),
                    buildEdit(connection, "Moved", otherServer.url(), "[]", null)), 400, "INVALID_REQUEST");
            assertError(owner.put(pathOf(connection), buildEdit(connection, "Moved", otherServer.url(),
                    "[" + HEADERS_KEPT + "]", "{\"bearerToken\": \"fresh\"}")), 400, "INVALID_REQUEST");

            owner.post(pathOf(connection) + "/test", "{}");
            assertThat(otherServer.messages()).isEmpty();
        }
        assertThat(json(owner.get(pathOf(connection))).get("url").asString()).isEqualTo(server.url());
    }

    @Test
    void discardsATestOfSettingsThatChangedMeanwhile() throws InterruptedException {
        JsonNode connection = createConnection("Raced");
        Held held = new Held(new CountDownLatch(1), new CountDownLatch(1));
        server.queueAnswers(held);

        CompletableFuture<HttpResponse<String>> test = CompletableFuture
                .supplyAsync(() -> owner.post(pathOf(connection) + "/test", "{}"));
        assertThat(held.arrived().await(5, TimeUnit.SECONDS)).isTrue();
        saveEdit(connection, "Raced", server.url(), "[]", null);
        held.release().countDown();

        assertError(test.join(), 409, "MCP_CONNECTION_SETTINGS_CHANGED");
        assertThat(json(owner.get(pathOf(connection))).get("testResult").asString()).isEqualTo("UNTESTED");
        assertError(enable(connection), 409, "MCP_CONNECTION_NOT_TESTED");
    }

    @Test
    void keepsTheResultOfTheTestThatStartedLast() throws InterruptedException {
        JsonNode connection = createConnection("Overlapping");
        Held held = new Held(new CountDownLatch(1), new CountDownLatch(1));
        server.queueAnswers(held);

        CompletableFuture<HttpResponse<String>> earlierTest = CompletableFuture
                .supplyAsync(() -> owner.post(pathOf(connection) + "/test", "{}"));
        assertThat(held.arrived().await(5, TimeUnit.SECONDS)).isTrue();
        server.queueStatus(401);
        JsonNode laterResult = json(owner.post(pathOf(connection) + "/test", "{}"));
        held.release().countDown();

        assertThat(laterResult.get("testResult").asString()).isEqualTo("FAILED");
        assertThat(earlierTest.join().statusCode()).isEqualTo(200);
        assertThat(json(earlierTest.join())).isEqualTo(laterResult);
        assertThat(json(owner.get(pathOf(connection)))).isEqualTo(laterResult);
        assertError(enable(connection), 409, "MCP_CONNECTION_NOT_TESTED");
    }

    @Test
    void logsTheStartOfAnUpgradeThatFailsItsTest() {
        JsonNode connection = createConnection("Logged");
        saveTemplateVersion(1, "BEARER_TOKEN", "[]");
        server.queueStatus(401);

        try (LogCapture logs = LogCapture.begin()) {
            owner.post(pathOf(connection) + "/upgrade", buildUpgrade(connection, 2, "[]", null));

            assertThat(logs.text()).contains("MCP connection upgrade started", "MCP connection upgrade refused");
        }
    }

    @Test
    void keepsAnActiveConnectionEnabledWhenARetestFails() {
        JsonNode connection = createEnabledConnection("Retested");
        server.queueStatus(401);

        JsonNode retested = json(owner.post(pathOf(connection) + "/test", "{}"));

        assertThat(retested.get("enabled").asBoolean()).isTrue();
        assertThat(retested.get("testResult").asString()).isEqualTo("FAILED");
        assertThat(retested.get("testFailureReason").asString()).isEqualTo("AUTHENTICATION_FAILED");
        assertThat(retested.get("testFailureDescription").asString())
                .isEqualTo("The server rejected the credentials.");
    }

    @Test
    void needsAnotherSuccessfulTestToEnableAgainAfterAFailedRetest() {
        JsonNode connection = createEnabledConnection("Disabled");
        server.queueStatus(401);
        owner.post(pathOf(connection) + "/test", "{}");

        assertThat(owner.patch(pathOf(connection) + "/enabled", "{\"enabled\": false}").statusCode()).isEqualTo(200);

        assertError(enable(connection), 409, "MCP_CONNECTION_NOT_TESTED");
    }

    @Test
    void recordsOneSuccessAfterTwoTemporaryFailures() {
        JsonNode connection = createConnection("Retried");
        server.queueStatus(503);
        server.queueStatus(503);

        JsonNode tested = json(owner.post(pathOf(connection) + "/test", "{}"));

        assertThat(tested.get("testResult").asString()).isEqualTo("SUCCESS");
        assertThat(server.attemptCount()).isEqualTo(3);
    }

    @Test
    void stopsWithoutAnotherRequestWhenTheServerAsksToWaitTooLong() {
        JsonNode connection = createConnection("Limited");
        server.queueAnswers(new Status(429, Map.of("Retry-After", "30")));

        JsonNode tested = json(owner.post(pathOf(connection) + "/test", "{}"));

        assertThat(tested.get("testFailureReason").asString()).isEqualTo("RATE_LIMITED");
        assertThat(server.attemptCount()).isEqualTo(1);
    }

    @Test
    void upgradesWithTheProjectUrlAndNewHeaderDefaults() {
        JsonNode connection = createEnabledConnection("Upgraded");
        saveTemplateVersion(1, "BEARER_TOKEN",
                "[{\"name\": \"X-Mode\", \"defaultValue\": \"readonly\", \"isSecret\": false}]");
        assertThat(json(owner.get(pathOf(connection))).get("availableVersionNumber").asLong()).isEqualTo(2);

        JsonNode proposal = json(owner.get(pathOf(connection) + "/upgrade"));
        assertThat(proposal.get("url").asString()).isEqualTo(server.url());
        assertThat(proposal.get("isCredentialEntryRequired").asBoolean()).isFalse();
        assertThat(findHeader(proposal, "X-Mode").get("value").asString()).isEqualTo("readonly");
        assertThat(findHeader(proposal, "X-Secret").get("hasStoredValue").asBoolean()).isTrue();

        HttpResponse<String> upgraded = owner.post(pathOf(connection) + "/upgrade", buildUpgrade(connection, 2,
                "[" + HEADERS_KEPT + ", {\"name\": \"X-Mode\", \"value\": \"readonly\", \"isSecret\": false}]", null));

        assertThat(upgraded.statusCode()).as(upgraded.body()).isEqualTo(200);
        JsonNode changed = json(upgraded);
        assertThat(changed.get("templateVersionNumber").asLong()).isEqualTo(2);
        assertThat(changed.get("availableVersionNumber").isNull()).isTrue();
        assertThat(changed.get("url").asString()).isEqualTo(server.url());
        assertThat(changed.get("enabled").asBoolean()).isTrue();
        assertThat(changed.get("testResult").asString()).isEqualTo("SUCCESS");
        assertThat(server.messages().getLast().headers().getFirst("X-Mode")).isEqualTo("readonly");
        assertThat(server.messages().getLast().headers().getFirst("Authorization")).isEqualTo("Bearer " + TOKEN);
    }

    @Test
    void leavesTheConnectionAsItWasWhenAnUpgradeFailsItsTest() {
        JsonNode connection = createEnabledConnection("Kept");
        JsonNode before = json(owner.get(pathOf(connection)));
        saveTemplateVersion(1, "BEARER_TOKEN", "[]");
        server.queueStatus(401);

        HttpResponse<String> refused = owner.post(pathOf(connection) + "/upgrade", buildUpgrade(before, 2, "[]",
                "{\"bearerToken\": \"wrong\"}"));

        assertError(refused, 422, "MCP_UPGRADE_TEST_FAILED");
        assertThat(refused.body()).contains("rejected the credentials").doesNotContain("wrong\"");
        JsonNode after = json(owner.get(pathOf(connection)));
        assertThat(after.get("templateVersionNumber").asLong()).isEqualTo(1);
        for (String field : List.of("url", "headers", "enabled", "testResult", "testedAt", "version")) {
            assertThat(after.get(field)).as(field).isEqualTo(before.get(field));
        }

        assertThat(json(owner.post(pathOf(connection) + "/test", "{}")).get("testResult").asString())
                .isEqualTo("SUCCESS");
        assertThat(server.messages().getLast().headers().getFirst("Authorization")).isEqualTo("Bearer " + TOKEN);
    }

    @Test
    void needsFreshCredentialsWhenAnUpgradeChangesTheAuthenticationType() {
        JsonNode connection = createConnection("Retyped");
        saveTemplateVersion(1, "BASIC", "[]");

        assertThat(json(owner.get(pathOf(connection) + "/upgrade")).get("isCredentialEntryRequired").asBoolean())
                .isTrue();
        assertError(owner.post(pathOf(connection) + "/upgrade", buildUpgrade(connection, 2, "[]", null)), 400,
                "INVALID_REQUEST");
        HttpResponse<String> upgraded = owner.post(pathOf(connection) + "/upgrade", buildUpgrade(connection, 2, "[]",
                "{\"username\": \"ann\", \"password\": \"pw\"}"));

        assertThat(json(upgraded).get("authenticationType").asString()).isEqualTo("BASIC");
        assertThat(json(upgraded).get("enabled").asBoolean()).isFalse();
    }

    @Test
    void rejectsAnUpgradeWhoseTargetWasReplacedDuringTheTest() throws InterruptedException {
        JsonNode connection = createConnection("Overtaken");
        saveTemplateVersion(1, "BEARER_TOKEN", "[]");
        Held held = new Held(new CountDownLatch(1), new CountDownLatch(1));
        server.queueAnswers(held);

        CompletableFuture<HttpResponse<String>> upgrade = CompletableFuture.supplyAsync(
                () -> owner.post(pathOf(connection) + "/upgrade", buildUpgrade(connection, 2, "[]", null)));
        assertThat(held.arrived().await(5, TimeUnit.SECONDS)).isTrue();
        saveTemplateVersion(2, "BEARER_TOKEN", "[]");
        held.release().countDown();

        assertError(upgrade.join(), 409, "MCP_TEMPLATE_VERSION_UNAVAILABLE");
        JsonNode after = json(owner.get(pathOf(connection)));
        assertThat(after.get("templateVersionNumber").asLong()).isEqualTo(1);
        assertThat(after.get("availableVersionNumber").asLong()).isEqualTo(3);
    }

    @Test
    void rejectsAnUpgradeWhoseConnectionChangedDuringTheTest() throws InterruptedException {
        JsonNode connection = createConnection("Edited meanwhile");
        saveTemplateVersion(1, "BEARER_TOKEN", "[]");
        Held held = new Held(new CountDownLatch(1), new CountDownLatch(1));
        server.queueAnswers(held);

        CompletableFuture<HttpResponse<String>> upgrade = CompletableFuture.supplyAsync(
                () -> owner.post(pathOf(connection) + "/upgrade", buildUpgrade(connection, 2, "[]", null)));
        assertThat(held.arrived().await(5, TimeUnit.SECONDS)).isTrue();
        saveEdit(connection, "Edited meanwhile", server.url(), "[]", null);
        held.release().countDown();

        assertError(upgrade.join(), 409, "MCP_CONNECTION_SETTINGS_CHANGED");
        assertThat(json(owner.get(pathOf(connection))).get("templateVersionNumber").asLong()).isEqualTo(1);
    }

    @Test
    void keepsConnectionsUsableAfterTheirTemplateIsDisabledAndDeleted() {
        JsonNode connection = createEnabledConnection("Orphaned");
        saveTemplateVersion(1, "BEARER_TOKEN", "[]");

        admin.patch(TEMPLATES + "/" + template + "/enabled", "{\"enabled\": false}");
        assertThat(json(owner.get(pathOf(connection))).get("availableVersionNumber").isNull()).isTrue();
        assertThat(admin.delete(TEMPLATES + "/" + template).statusCode()).isEqualTo(204);

        JsonNode after = json(owner.post(pathOf(connection) + "/test", "{}"));
        assertThat(after.get("enabled").asBoolean()).isTrue();
        assertThat(after.get("testResult").asString()).isEqualTo("SUCCESS");
        assertError(owner.get(pathOf(connection) + "/upgrade"), 409, "MCP_TEMPLATE_VERSION_UNAVAILABLE");
        assertThat(saveEdit(after, "Renamed", server.url(), "[" + HEADERS_KEPT + "]", null).get("enabled").asBoolean())
                .isTrue();
    }

    @Test
    void clearsTheSecretsOfADeletedConnectionAndLeavesOthersAlone() {
        JsonNode deleted = createEnabledConnection("Deleted");
        JsonNode other = createEnabledConnection("Other");
        server.reset();

        assertThat(owner.delete(pathOf(deleted)).statusCode()).isEqualTo(204);

        assertError(owner.get(pathOf(deleted)), 404, "MCP_CONNECTION_NOT_FOUND");
        assertError(owner.post(pathOf(deleted) + "/test", "{}"), 404, "MCP_CONNECTION_NOT_FOUND");
        assertError(enable(deleted), 404, "MCP_CONNECTION_NOT_FOUND");
        assertError(owner.delete(pathOf(deleted)), 404, "MCP_CONNECTION_NOT_FOUND");
        assertThat(server.messages()).isEmpty();
        Map<String, Object> row = jdbcClient.sql("""
                SELECT enabled, encrypted_credentials, headers::text AS headers, deleted_at FROM mcp_connection
                WHERE id = :id
                """).param("id", idOf(deleted)).query().singleRow();
        assertThat(row.get("enabled")).isEqualTo(false);
        assertThat(row.get("encrypted_credentials")).isNull();
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat((String) row.get("headers")).contains("X-Org").doesNotContain("X-Secret");

        assertThat(json(owner.post(pathOf(other) + "/test", "{}")).get("testResult").asString()).isEqualTo("SUCCESS");
        assertThat(json(owner.get(connections())).get("content")).hasSize(1);
        assertThat(createConnection("deleted").get("name").asString()).isEqualTo("deleted");
    }

    @Test
    void refusesEveryoneButAdminsAndTheProjectsOwners() {
        JsonNode connection = createConnection("Guarded");
        saveTemplateVersion(1, "BEARER_TOKEN", "[]");
        Actor otherOwner = new IncidentTestUsers(port, identityProvider, jdbcClient).team().owner();
        server.reset();

        for (Actor actor : List.of(team.onCall(), team.stakeholder(), otherOwner)) {
            assertError(actor.get(projectPath("/mcp-templates")), 403, "FORBIDDEN");
            assertError(actor.get(connections()), 403, "FORBIDDEN");
            assertError(actor.post(connections(), buildNewConnection("New", server.url())), 403, "FORBIDDEN");
            assertError(actor.get(pathOf(connection)), 403, "FORBIDDEN");
            assertError(actor.put(pathOf(connection), buildEdit(connection, "New", server.url(), "[]", null)), 403,
                    "FORBIDDEN");
            assertError(actor.patch(pathOf(connection) + "/enabled", "{\"enabled\": true}"), 403, "FORBIDDEN");
            assertError(actor.post(pathOf(connection) + "/test", "{}"), 403, "FORBIDDEN");
            assertError(actor.get(pathOf(connection) + "/upgrade"), 403, "FORBIDDEN");
            assertError(actor.post(pathOf(connection) + "/upgrade", buildUpgrade(connection, 2, "[]", null)), 403,
                    "FORBIDDEN");
            assertError(actor.delete(pathOf(connection)), 403, "FORBIDDEN");
        }

        assertThat(server.messages()).isEmpty();
        assertThat(admin.get(pathOf(connection)).statusCode()).isEqualTo(200);
        assertThat(json(owner.get("/api/v1/me/permissions?size=100")).toString()).contains("MANAGE_MCP_CONNECTIONS");
    }

    @Test
    void neverFindsAConnectionThroughAnotherProject() {
        JsonNode connection = createConnection("Elsewhere");
        Team otherTeam = new IncidentTestUsers(port, identityProvider, jdbcClient).team();
        String throughOtherProject = "/api/v1/projects/" + otherTeam.project() + "/mcp-connections/"
                + idOf(connection);

        assertError(otherTeam.owner().get(throughOtherProject), 404, "MCP_CONNECTION_NOT_FOUND");
        assertError(otherTeam.owner().post(throughOtherProject + "/test", "{}"), 404, "MCP_CONNECTION_NOT_FOUND");
        assertError(otherTeam.owner().delete(throughOtherProject), 404, "MCP_CONNECTION_NOT_FOUND");
        assertError(admin.get("/api/v1/projects/" + UUID.randomUUID() + "/mcp-connections"), 404,
                "PROJECT_NOT_FOUND");
    }

    @Test
    void refusesStaleEditsTakenNamesAndBrokenSettings() {
        JsonNode connection = createConnection("First");
        createConnection("Second");
        saveEdit(connection, "First", server.url(), "[" + HEADERS_KEPT + "]", null);

        assertError(owner.put(pathOf(connection), buildEdit(connection, "Late", server.url(), "[]", null)), 409,
                "MCP_CONNECTION_VERSION_CONFLICT");
        JsonNode current = json(owner.get(pathOf(connection)));
        assertError(owner.put(pathOf(connection), buildEdit(current, "SECOND", server.url(), "[]", null)), 409,
                "MCP_CONNECTION_NAME_ALREADY_EXISTS");
        assertError(owner.post(connections(), buildNewConnection("second", server.url())), 409,
                "MCP_CONNECTION_NAME_ALREADY_EXISTS");
        assertError(owner.post(connections(), buildNewConnection("Third", "ftp://example.com")), 400,
                "INVALID_REQUEST");
        assertError(owner.get(connections() + "?size=101"), 400, "INVALID_REQUEST");
    }

    @Test
    void listsConnectionsByNameInPages() {
        createConnection("beta");
        createConnection("Alpha");

        JsonNode page = json(owner.get(connections() + "?size=1"));

        assertThat(page.get("totalElements").asInt()).isEqualTo(2);
        JsonNode first = page.get("content").get(0);
        assertThat(first.get("name").asString()).isEqualTo("Alpha");
        assertThat(List.copyOf(first.propertyNames())).containsExactlyInAnyOrder("id", "name", "templateName",
                "templateVersionNumber", "availableVersionNumber", "enabled", "testResult", "testFailureReason",
                "testFailureDescription", "testedAt");
    }

    private record Edit(String url, String headers, String credentials) {
    }

    private static final String HEADERS = """
            {"name": "X-Org", "value": "main", "isSecret": false},
            {"name": "X-Secret", "value": "%s", "isSecret": true}""".formatted(HEADER_SECRET);

    // The same headers as an edit form sends them, which never knew the secret.
    private static final String HEADERS_KEPT = """
            {"name": "X-Org", "value": "main", "isSecret": false}, {"name": "X-Secret", "isSecret": true}""";

    private UUID createTemplate(String authenticationType) {
        HttpResponse<String> created = admin.post(TEMPLATES, "{\"name\": \"Template " + UUID.randomUUID()
                + "\", \"authenticationType\": \"" + authenticationType + "\"}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return idOf(json(created));
    }

    private void saveTemplateVersion(long editedVersionNumber, String authenticationType, String headers) {
        HttpResponse<String> saved = admin.put(TEMPLATES + "/" + template, """
                {"versionNumber": %d, "name": "Template %s", "authenticationType": "%s", "headers": %s}
                """.formatted(editedVersionNumber, UUID.randomUUID(), authenticationType, headers));
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
    }

    private JsonNode createConnection(String name) {
        return createConnection(name, server.url());
    }

    private JsonNode createConnection(String name, String url) {
        HttpResponse<String> created = owner.post(connections(), buildNewConnection(name, url));
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    private JsonNode createEnabledConnection(String name) {
        JsonNode connection = createConnection(name);
        assertThat(json(owner.post(pathOf(connection) + "/test", "{}")).get("testResult").asString())
                .isEqualTo("SUCCESS");
        HttpResponse<String> enabled = enable(connection);
        assertThat(enabled.statusCode()).as(enabled.body()).isEqualTo(200);
        return json(enabled);
    }

    private HttpResponse<String> enable(JsonNode connection) {
        return owner.patch(pathOf(connection) + "/enabled", "{\"enabled\": true}");
    }

    private JsonNode saveEdit(JsonNode connection, String name, String url, String headers, String credentials) {
        HttpResponse<String> saved = owner.put(pathOf(connection),
                buildEdit(connection, name, url, headers, credentials));
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        return json(saved);
    }

    private String buildNewConnection(String name, String url) {
        return buildNewConnection(template, 1, name, url);
    }

    private static String buildNewConnection(UUID templateId, long versionNumber, String name, String url) {
        return """
                {"templateId": "%s", "templateVersionNumber": %d, "name": "%s", "url": "%s", "headers": [%s],
                 "credentials": {"bearerToken": "%s"}}
                """.formatted(templateId, versionNumber, name, url, HEADERS, TOKEN);
    }

    private static String buildEdit(JsonNode connection, String name, String url, String headers,
            String credentials) {
        return """
                {"version": %d, "name": "%s", "url": "%s", "headers": %s, "credentials": %s}
                """.formatted(connection.get("version").asLong(), name, url, headers, credentials);
    }

    private static String buildUpgrade(JsonNode connection, long versionNumber, String headers, String credentials) {
        return """
                {"version": %d, "templateVersionNumber": %d, "url": "%s", "headers": %s, "credentials": %s}
                """.formatted(connection.get("version").asLong(), versionNumber, server.url(), headers, credentials);
    }

    private static JsonNode findHeader(JsonNode settings, String name) {
        return settings.get("headers").valueStream().filter(header -> header.get("name").asString().equals(name))
                .findFirst().orElseThrow();
    }

    private static UUID idOf(JsonNode resource) {
        return UUID.fromString(resource.get("id").asString());
    }

    private String connections() {
        return projectPath("/mcp-connections");
    }

    private String pathOf(JsonNode connection) {
        return connections() + "/" + idOf(connection);
    }

    private String projectPath(String path) {
        return "/api/v1/projects/" + team.project() + path;
    }
}
