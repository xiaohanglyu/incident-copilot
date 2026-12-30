package dev.xiaohanglyu.incidentcopilot.tool;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.IncidentCopilotApplication;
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
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.REGISTRATION_ID;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The global and project tool catalogs over real sessions. {@code calculate} is disabled
 * here, so the catalogs differ by one unavailable tool.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "incident-copilot.ai.tools.disabled=calculate")
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class ToolCatalogIT {

    private static final String TOOLS = "/api/v1/tools";
    private static final List<String> ALL_TOOLS = List.of("calculate", "convert_timestamp", "get_current_time",
            "get_incident", "get_incident_timeline", "search_incidents");
    private static final List<String> AVAILABLE_TOOLS = List.of("convert_timestamp", "get_current_time",
            "get_incident", "get_incident_timeline", "search_incidents");
    private static final FakeOidcProvider identityProvider = FakeOidcProvider.start(REGISTRATION_ID);

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    private IncidentTestUsers users;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @BeforeEach
    void createUsers() {
        users = new IncidentTestUsers(port, identityProvider, jdbcClient);
    }

    @AfterEach
    void resetProvider() {
        identityProvider.reset();
    }

    @AfterAll
    static void stopProvider() {
        identityProvider.close();
    }

    // Global catalog

    @Test
    void answersBothCatalogsWith401WithoutASession() {
        TestBrowser anonymous = new TestBrowser(port, REGISTRATION_ID);

        assertError(anonymous.get(TOOLS), 401, "UNAUTHENTICATED");
        assertError(anonymous.get(projectTools(UUID.randomUUID())), 401, "UNAUTHENTICATED");
    }

    @Test
    void showsAnAdminEveryToolOnceIncludingAnUnavailableOne() {
        Team team = users.team();

        HttpResponse<String> response = team.admin().get(TOOLS);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode page = json(response);
        assertThat(page.get("page").asInt()).isZero();
        assertThat(page.get("size").asInt()).isEqualTo(10);
        assertThat(page.get("totalElements").asLong()).isEqualTo(6);
        assertThat(names(page)).containsExactlyElementsOf(ALL_TOOLS);

        JsonNode calculate = page.get("content").get(0);
        assertThat(List.copyOf(calculate.propertyNames())).containsExactlyInAnyOrder("name", "description", "source",
                "riskLevel", "available", "inputSchema", "requiredPermissions");
        assertThat(calculate.get("available").asBoolean()).isFalse();
        assertThat(page.get("content").valueStream().filter(tool -> tool.get("available").asBoolean()).count())
                .isEqualTo(5);
        assertThat(page.get("content").valueStream()).allSatisfy(tool -> {
            assertThat(tool.get("source").asString()).isEqualTo("BUILT_IN");
            assertThat(tool.get("riskLevel").asString()).isEqualTo("READ_ONLY");
            assertThat(tool.get("description").asString()).isNotBlank();
            assertThat(tool.get("inputSchema").get("additionalProperties").asBoolean()).isFalse();
        });
    }

    @Test
    void listsThePermissionsEachToolNeedsToRun() {
        JsonNode content = json(users.team().admin().get(TOOLS + "?size=100")).get("content");

        for (JsonNode tool : content) {
            List<String> permissions = tool.get("requiredPermissions").valueStream()
                    .map(permission -> permission.get("permission").asString() + "@"
                            + permission.get("target").asString())
                    .toList();

            if (tool.get("name").asString().contains("incident")) {
                assertThat(permissions).as(tool.get("name").asString()).containsExactly(
                        "CONTINUE_INVESTIGATION@CURRENT_INCIDENT", "VIEW_INCIDENT@RETURNED_INCIDENTS");
            } else {
                assertThat(permissions).as(tool.get("name").asString())
                        .containsExactly("CONTINUE_INVESTIGATION@CURRENT_INCIDENT");
            }
        }
    }

    @Test
    void refusesTheGlobalCatalogToEveryProjectRole() {
        Team team = users.team();

        for (Actor actor : List.of(team.owner(), team.onCall(), team.stakeholder())) {
            assertError(actor.get(TOOLS), 403, "FORBIDDEN");
        }
    }

    @Test
    void pagesTheGlobalCatalogAndRejectsInvalidPagination() {
        Actor admin = users.team().admin();

        JsonNode second = json(admin.get(TOOLS + "?page=1&size=4"));
        assertThat(names(second)).containsExactly("get_incident_timeline", "search_incidents");
        assertThat(second.get("totalElements").asLong()).isEqualTo(6);
        assertThat(second.get("totalPages").asInt()).isEqualTo(2);

        for (String query : List.of("?size=0", "?size=101", "?page=-1", "?page=x", "?sort=name", "?available=true")) {
            assertError(admin.get(TOOLS + query), 400, "INVALID_REQUEST");
        }
    }

    // Project catalog

    @Test
    void showsOwnersAndOnCallEngineersOnlyTheAvailableToolsOfTheirProject() {
        Team team = users.team();

        for (Actor actor : List.of(team.owner(), team.onCall())) {
            HttpResponse<String> response = actor.get(projectTools(team.project()));
            assertThat(response.statusCode()).as(actor.name()).isEqualTo(200);
            JsonNode page = json(response);
            assertThat(names(page)).as(actor.name()).containsExactlyElementsOf(AVAILABLE_TOOLS);
            assertThat(page.get("totalElements").asLong()).as(actor.name()).isEqualTo(5);
        }
    }

    @Test
    void letsAnOwnerInspectRequiredInputsWithoutIntegrationManagement() {
        Team team = users.team();
        JsonNode permissions = json(team.owner().get("/api/v1/me/permissions?size=100")).get("content");
        assertThat(permissions.valueStream().map(grant -> grant.get("permission").asString()))
                .contains("VIEW_PROJECT_TOOLS").doesNotContain("MANAGE_TOOL_INTEGRATIONS", "VIEW_TOOL_REGISTRY");

        JsonNode timeline = json(team.owner().get(projectTools(team.project()) + "?page=0&size=10")).get("content")
                .valueStream().filter(tool -> tool.get("name").asString().equals("get_incident_timeline"))
                .findFirst().orElseThrow();

        JsonNode schema = timeline.get("inputSchema");
        assertThat(List.copyOf(schema.get("properties").propertyNames())).containsExactly("incidentId", "page", "size");
        assertThat(schema.get("properties").get("incidentId").get("type").asString()).isEqualTo("string");
        assertThat(schema.get("properties").get("page").get("type").asString()).isEqualTo("integer");
        assertThat(schema.get("required").valueStream().map(JsonNode::asString)).containsExactly("incidentId");
    }

    @Test
    void letsAnAdminWithoutMembershipOpenAnyProjectsCatalogEvenWhenDisabled() {
        Team team = users.team();
        assertThat(team.admin().get(projectTools(team.project())).statusCode()).isEqualTo(200);

        HttpResponse<String> disabled = team.admin().patch("/api/v1/projects/" + team.project() + "/status",
                "{\"status\":\"DISABLED\"}");
        assertThat(disabled.statusCode()).as(disabled.body()).isEqualTo(204);

        assertThat(names(json(team.admin().get(projectTools(team.project()))))).containsExactlyElementsOf(
                AVAILABLE_TOOLS);
        assertError(team.owner().get(projectTools(team.project())), 403, "FORBIDDEN");
        assertError(team.onCall().get(projectTools(team.project())), 403, "FORBIDDEN");
    }

    @Test
    void answersAnAdminWith404AndOthersWith403ForAnUnknownProject() {
        Team team = users.team();
        UUID unknown = UUID.randomUUID();

        assertError(team.admin().get(projectTools(unknown)), 404, "PROJECT_NOT_FOUND");
        assertError(team.owner().get(projectTools(unknown)), 403, "FORBIDDEN");
    }

    @Test
    void refusesAStakeholderBothCatalogs() {
        Team team = users.team();

        assertError(team.stakeholder().get(TOOLS), 403, "FORBIDDEN");
        assertError(team.stakeholder().get(projectTools(team.project())), 403, "FORBIDDEN");
    }

    @Test
    void refusesAProjectWhereTheOwnerIsOnlyAStakeholder() {
        Team ownProject = users.team();
        Team otherProject = users.team();
        Actor owner = ownProject.owner();
        addMember(otherProject.owner(), otherProject.project(), owner, "STAKEHOLDER");

        assertThat(owner.get(projectTools(ownProject.project())).statusCode()).isEqualTo(200);
        assertError(owner.get(projectTools(otherProject.project())), 403, "FORBIDDEN");
    }

    @Test
    void refusesAProjectOutsideTheCallersGrants() {
        Team ownProject = users.team();
        Team otherProject = users.team();

        for (Actor actor : List.of(ownProject.owner(), ownProject.onCall())) {
            assertError(actor.get(projectTools(otherProject.project())), 403, "FORBIDDEN");
        }
    }

    @Test
    void blocksTheNextRequestOnceTheLastQualifyingRoleIsRemoved() {
        Team team = users.team();
        Actor onCall = team.onCall();
        Actor owner = team.owner();
        assertThat(onCall.get(projectTools(team.project())).statusCode()).isEqualTo(200);

        HttpResponse<String> demoted = owner.browser().sendJson("PUT",
                "/api/v1/projects/" + team.project() + "/members/" + onCall.id() + "/roles",
                "{\"roles\":[\"STAKEHOLDER\"]}", owner.csrfHeader(), owner.csrfToken());
        assertThat(demoted.statusCode()).as(demoted.body()).isEqualTo(204);
        assertError(onCall.get(projectTools(team.project())), 403, "FORBIDDEN");

        HttpResponse<String> removed = owner.browser().sendJson("DELETE",
                "/api/v1/projects/" + team.project() + "/members/" + team.teammate().id(), null, owner.csrfHeader(),
                owner.csrfToken());
        assertThat(removed.statusCode()).as(removed.body()).isEqualTo(204);
        assertError(team.teammate().get(projectTools(team.project())), 403, "FORBIDDEN");
    }

    @Test
    void pagesTheProjectCatalogAfterLeavingUnavailableToolsOut() {
        Team team = users.team();

        JsonNode last = json(team.owner().get(projectTools(team.project()) + "?page=2&size=2"));
        assertThat(names(last)).containsExactly("search_incidents");
        assertThat(last.get("totalElements").asLong()).isEqualTo(5);
        assertThat(last.get("totalPages").asInt()).isEqualTo(3);

        for (String query : List.of("?size=0", "?size=101", "?page=-1", "?projectId=" + team.project())) {
            assertError(team.owner().get(projectTools(team.project()) + query), 400, "INVALID_REQUEST");
        }
    }

    @Test
    void checksTheProjectCatalogQueryAfterAuthorizationButBeforeTheProjectLookup() {
        Team team = users.team();

        assertError(team.admin().get(projectTools(UUID.randomUUID()) + "?size=0"), 400, "INVALID_REQUEST");
        assertError(team.stakeholder().get(projectTools(team.project()) + "?size=0"), 403, "FORBIDDEN");
    }

    @Test
    void showsAnEmptyProjectCatalogWhenEveryToolIsDisabled() {
        try (ConfigurableApplicationContext instance = startInstance(String.join(",", ALL_TOOLS))) {
            IncidentTestUsers onInstance = new IncidentTestUsers(portOf(instance), identityProvider, jdbcClient);
            Team team = onInstance.team();

            JsonNode page = json(team.owner().get(projectTools(team.project())));
            assertThat(page.get("content").size()).isZero();
            assertThat(page.get("totalElements").asLong()).isZero();

            JsonNode global = json(team.admin().get(TOOLS));
            assertThat(global.get("totalElements").asLong()).isEqualTo(6);
            assertThat(global.get("content").valueStream()).noneMatch(tool -> tool.get("available").asBoolean());
        }
    }

    @Test
    void refusesToStartWhenADisabledNameMatchesNoTool() {
        assertThatThrownBy(() -> startInstance("calculater").close())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .rootCause().hasMessageContaining("calculater");
    }

    // Helpers

    private static String projectTools(UUID projectId) {
        return "/api/v1/projects/" + projectId + "/tools";
    }

    private static List<String> names(JsonNode page) {
        return page.get("content").valueStream().map(tool -> tool.get("name").asString()).toList();
    }

    private static void addMember(Actor owner, UUID project, Actor member, String role) {
        HttpResponse<String> added = owner.post("/api/v1/projects/" + project + "/members",
                "{\"userId\":\"" + member.id() + "\",\"roles\":[\"" + role + "\"]}");
        assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
    }

    private static ConfigurableApplicationContext startInstance(String disabledTools) {
        List<String> arguments = new ArrayList<>(List.of("--server.port=0",
                "--spring.datasource.url=" + SharedSessionContainers.postgres.getJdbcUrl(),
                "--spring.datasource.username=" + SharedSessionContainers.postgres.getUsername(),
                "--spring.datasource.password=" + SharedSessionContainers.postgres.getPassword(),
                "--spring.data.redis.host=" + SharedSessionContainers.redis.getHost(),
                "--spring.data.redis.port=" + SharedSessionContainers.redis.getMappedPort(6379),
                "--spring.data.redis.password=",
                "--TOOLS_DISABLED=" + disabledTools));
        arguments.addAll(identityProvider.arguments());
        return new SpringApplicationBuilder(IncidentCopilotApplication.class)
                .profiles("test")
                .run(arguments.toArray(String[]::new));
    }

    private static int portOf(ConfigurableApplicationContext context) {
        return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }
}
