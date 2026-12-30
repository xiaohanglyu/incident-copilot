package dev.xiaohanglyu.incidentcopilot.tool;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.investigation.repository.InvestigationSessionRepository;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotTool;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.ToolContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.REGISTRATION_ID;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class ToolExecutionIT {

    private static final FakeOidcProvider identityProvider = FakeOidcProvider.start(REGISTRATION_ID);

    private static final String CALCULATE = """
            {"toolName":"calculate","arguments":{"expression":"2 + 3 * 4"}}""";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private InvestigationSessionRepository sessions;

    @Autowired
    private SlowTool slowTool;

    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeConfiguration {
        @Bean
        SlowTool slowTool() {
            return new SlowTool();
        }
    }

    record EmptyInput() {}

    static class SlowTool implements CopilotTool<EmptyInput, String> {
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch completed = new CountDownLatch(1);

        @Override
        public Class<EmptyInput> inputType() {
            return EmptyInput.class;
        }

        @Override
        public CopilotToolDefinition definition() {
            return CopilotToolDefinition.builtIn("slow", "Delayed read", CopilotToolDefinition.GENERAL);
        }

        @Override
        public String execute(ToolContext context, EmptyInput input) {
            calls.incrementAndGet();
            try {
                Thread.sleep(15000);
            } catch (InterruptedException cancelled) {
                // Simulate a handler that still returns after cancellation.
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            } finally {
                completed.countDown();
            }
            return "late";
        }
    }

    private IncidentTestUsers users;
    private Team team;
    private Actor investigator;
    private String path;
    private String endpoint;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @AfterEach
    void resetProvider() {
        identityProvider.reset();
    }

    @AfterAll
    static void stopProvider() {
        identityProvider.close();
    }

    @BeforeEach
    void startInvestigation() {
        users = new IncidentTestUsers(port, identityProvider, jdbcClient);
        team = users.team();
        investigator = team.onCall();
        String id = report(team, "Investigation");
        path = team.incidents() + "/" + id;
        changeStatus(path, "INVESTIGATING", 1);

        UUID session = sessions.insert(UUID.fromString(id), false, "Session", "retired", investigator.id());
        endpoint = path + "/investigation-sessions/" + session + "/tool-executions";
    }

    @Test
    void preservesOneTimedOutExecutionEvenWhenTheHandlerReturnsLater() throws InterruptedException {
        var response = investigator.post(endpoint, request("slow", "{}"));
        assertError(response, 504, "EXECUTION_TIMEOUT");
        assertThat(json(response).has("data")).isFalse();
        slowTool.release.countDown();
        assertThat(slowTool.completed.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(slowTool.calls.get()).isOne();

        assertThat(jdbcClient.sql("""
                SELECT status FROM tool_execution WHERE request_id = ? AND tool_name = 'slow'
                AND error_code = 'EXECUTION_TIMEOUT' AND duration_ms >= 5000
                """).param(requestId(response)).query(String.class).list()).containsExactly("TIMED_OUT");
    }

    @Test
    void readsOtherReportsAndOrderedEventsWithoutChangingHistory() {
        String target = report(team, "Checkout latency");
        changeStatus(team.incidents() + "/" + target, "INVESTIGATING", 1);
        JsonNode before = json(investigator.get(path + "/timeline"));
        String messages = endpoint.replace("/tool-executions", "/messages");
        JsonNode history = json(investigator.get(messages));

        JsonNode matches = success("search_incidents", "{\"query\":\"CHECKOUT\"}");
        assertThat(matches.get("totalElements").asInt()).isOne();
        String found = matches.at("/content/0/incidentId").asString();
        assertThat(found).isEqualTo(target);
        String argument = "{\"incidentId\":\"" + found + "\"}";
        JsonNode details = success("get_incident", argument);
        assertThat(details.get("description").asString()).isEqualTo("Payments delayed");
        assertThat(details.get("status").asString()).isEqualTo("INVESTIGATING");
        assertThat(success("search_incidents", "{\"query\":\"" + details.get("incidentNumber").asString() + "\"}"))
                .isEqualTo(matches);
        JsonNode timeline = success("get_incident_timeline", argument);
        assertThat(timeline.at("/content/0/version").asInt()).isOne();
        assertThat(timeline.at("/content/1/version").asInt()).isEqualTo(2);
        assertThat(timeline.at("/content/1/newStatus").asString()).isEqualTo("INVESTIGATING");

        assertThat(json(investigator.get(path + "/timeline"))).isEqualTo(before);
        assertThat(json(investigator.get(messages))).isEqualTo(history);
    }

    @Test
    void concealsCrossProjectAndMissingTargets() {
        String other = report(users.team(), "Foreign incident");
        for (String tool : List.of("get_incident", "get_incident_timeline")) {
            for (String target : List.of(other, UUID.randomUUID().toString())) {
                var response = investigator.post(endpoint, request(tool, "{\"incidentId\":\"" + target + "\"}"));
                assertError(response, 404, "INCIDENT_NOT_FOUND");
                assertThat(json(response).get("message").asString()).isEqualTo("Incident not found.");
            }
        }
    }

    @Test
    void auditsOnlyVerifiedIdentifiersAndChecksScopeBeforeToolLookup() {
        assertError(new TestBrowser(port, REGISTRATION_ID).sendJson("POST", endpoint, CALCULATE), 401, "UNAUTHENTICATED");
        assertError(investigator.browser().sendJson("POST", endpoint, CALCULATE), 403, "FORBIDDEN");
        for (Actor actor : List.of(team.admin(), team.owner(), team.teammate(), team.stakeholder())) {
            var denied = actor.post(endpoint, request("secret_name", "{}"));
            assertError(denied, 403, "ACCESS_DENIED");
            assertThat(jdbcClient.sql("""
                    SELECT count(*) FROM tool_execution WHERE request_id = ? AND executed_by = ?
                    AND tool_name IS NULL AND session_id IS NULL AND status = 'FAILED' AND error_code = 'ACCESS_DENIED'
                    """).params(requestId(denied), actor.id()).query(Integer.class).single()).isOne();
        }
        assertError(investigator.post(endpoint.replaceFirst("sessions/[^/]+", "sessions/" + UUID.randomUUID()),
                CALCULATE), 403, "ACCESS_DENIED");
        assertError(investigator.post(endpoint, request("unknown", "{}")), 404, "TOOL_NOT_FOUND");
        assertThat(success("calculate", "{\"expression\":\"(2+3)*4\"}").asInt()).isEqualTo(20);

        jdbcClient.sql("DELETE FROM project_user_role WHERE project_id = ? AND user_id = ?")
                .params(team.project(), investigator.id()).update();
        assertError(investigator.post(endpoint, CALCULATE), 403, "ACCESS_DENIED");
    }

    @Test
    void refusesADisabledProjectAndAnUnrelatedSession() {
        String other = report(team, "Other incident");
        String unrelated = path + "/investigation-sessions/"
                + sessions.insert(UUID.fromString(other), false, "Other", "retired", investigator.id())
                + "/tool-executions";
        assertError(investigator.post(unrelated, CALCULATE), 403, "ACCESS_DENIED");

        jdbcClient.sql("UPDATE project SET status = 'DISABLED' WHERE id = ?").param(team.project()).update();
        assertError(investigator.post(endpoint, CALCULATE), 403, "ACCESS_DENIED");
    }

    @Test
    void recordsSafeErrorsByRequestIdAndChecksCurrentStatus() {
        assertThat(success("convert_timestamp", "{\"timestamp\":0}").get("iso8601").asString())
                .isEqualTo("1970-01-01T00:00:00Z");
        assertThat(success("get_current_time", "{}").asString()).endsWith("Z");
        for (String body : List.of(request("calculate", "{\"expression\":\"1/0\"}"),
                request("get_current_time", "{\"timeZone\":\"Secret/Zone\"}"),
                request("get_current_time", "{\"timeZone\":null}"),
                request("search_incidents", "{\"query\":\"hidden\",\"size\":\"10\"}"),
                request("convert_timestamp", "{\"timestamp\":\"2026-02-31T00:00:00Z\"}"),
                request("calculate", "{\"expression\":123}"),
                request("calculate", "{\"expression\":\"1\",\"projectId\":1}"),
                "{\"toolName\":\"calculate\",\"arguments\":{\"expression\":\"1\"},\"actor\":\"override\"}")) {
            var response = investigator.post(endpoint, body);
            assertError(response, 400, "INVALID_ARGUMENTS");
            String row = jdbcClient.sql("SELECT row_to_json(e)::text FROM tool_execution e WHERE request_id = ?")
                    .param(requestId(response)).query(String.class).single();
            assertThat(row).contains("FAILED", "INVALID_ARGUMENTS").doesNotContain("1/0", "Secret", "override", "expression");
        }
        changeStatus(path, "RESOLVED", 2);
        assertError(investigator.post(endpoint, CALCULATE), 409, "INVESTIGATION_NOT_ACTIVE");
    }

    private static UUID requestId(HttpResponse<String> response) {
        return UUID.fromString(response.headers().firstValue("X-Request-ID").orElseThrow());
    }

    private JsonNode success(String name, String arguments) {
        var response = investigator.post(endpoint, request(name, arguments));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        JsonNode execution = json(response);
        assertThat(execution.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(execution.get("durationMs").asLong()).isNotNegative();
        UUID id = UUID.fromString(execution.get("executionId").asString());
        assertThat(jdbcClient.sql("SELECT status FROM tool_execution WHERE id = ? AND request_id = ?")
                .params(id, requestId(response)).query(String.class).single()).isEqualTo("SUCCEEDED");
        return execution.get("data");
    }

    private static String request(String name, String arguments) {
        return "{\"toolName\":\"" + name + "\",\"arguments\":" + arguments + "}";
    }

    private static String report(Team team, String title) {
        var response = team.onCall().post(team.incidents(), """
                {"title":"%s","description":"Payments delayed","severity":"SEV2"}""".formatted(title));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return json(response).get("id").asString();
    }

    private void changeStatus(String path, String status, int version) {
        var response = investigator.patch(path + "/status", """
                {"status":"%s","version":%d}""".formatted(status, version));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }
}
