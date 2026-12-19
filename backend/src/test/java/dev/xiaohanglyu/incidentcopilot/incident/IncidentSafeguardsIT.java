package dev.xiaohanglyu.incidentcopilot.incident;

import java.net.http.HttpResponse;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentEventRepository;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * What protects an incident when something goes wrong: number collisions, a failed event
 * write, and Close while a postmortem review is required.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "incident-copilot.incident.postmortem-review-required=true")
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class IncidentSafeguardsIT {

    private static final FakeOidcProvider identityProvider = FakeOidcProvider
            .start(IncidentTestUsers.REGISTRATION_ID);
    private static final String REPORT = """
            {"title":"Checkout returns 502","description":"Customers cannot pay.","severity":"SEV2"}
            """;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    @MockitoSpyBean
    private IncidentRepository incidentRepository;

    @MockitoSpyBean
    private IncidentEventRepository eventRepository;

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

    @Test
    void retriesANumberCollisionWithANewId() {
        Team team = users.team();
        JsonNode existing = report(team);
        UUID taken = sameNumberAs(existing);
        clearInvocations(incidentRepository);
        doReturn(taken).doCallRealMethod().when(incidentRepository).generateId();

        JsonNode created = report(team);

        assertThat(created.get("id").asString()).isNotEqualTo(taken.toString());
        assertThat(created.get("incidentNumber")).isNotEqualTo(existing.get("incidentNumber"));
        verify(incidentRepository, times(2)).generateId();
        assertThat(count(team.project())).isEqualTo(2);
    }

    @Test
    void givesUpAfterThreeRetriesAndKeepsNothing() {
        Team team = users.team();
        JsonNode existing = report(team);
        clearInvocations(incidentRepository);
        doReturn(sameNumberAs(existing)).when(incidentRepository).generateId();

        HttpResponse<String> failed = team.owner().post(team.incidents(), REPORT);

        assertError(failed, 500, "INCIDENT_NUMBER_UNAVAILABLE");
        verify(incidentRepository, times(4)).generateId();
        assertThat(count(team.project())).isEqualTo(1);
        assertThat(events(team.project())).isEqualTo(1);
    }

    @Test
    void keepsNoIncidentWhenItsCreationEventCannotBeWritten() {
        Team team = users.team();
        doThrow(new DataAccessResourceFailureException("event store down")).when(eventRepository)
                .append(any(), anyLong(), any(), any(), any(), any(), any());

        HttpResponse<String> failed = team.owner().post(team.incidents(), REPORT);

        assertError(failed, 500, "INTERNAL_ERROR");
        assertThat(failed.body()).doesNotContain("event store down");
        assertThat(count(team.project())).isZero();
    }

    @Test
    void leavesTheIncidentAndHistoryUnchangedWhenAnEventWriteFails() {
        Team team = users.team();
        JsonNode incident = report(team);
        doThrow(new DataAccessResourceFailureException("event store down")).when(eventRepository)
                .append(any(), anyLong(), any(), any(), any(), any(), any());

        assertError(team.owner().patch(path(team, incident) + "/status", "{\"status\":\"INVESTIGATING\",\"version\":1}"),
                500, "INTERNAL_ERROR");
        assertError(team.owner().patch(path(team, incident), "{\"version\":1,\"title\":\"Renamed\"}"), 500,
                "INTERNAL_ERROR");

        doCallRealMethod().when(eventRepository).append(any(), anyLong(), any(), any(), any(), any(), any());
        JsonNode current = json(team.owner().get(path(team, incident)));
        assertThat(current.get("status").asString()).isEqualTo("OPEN");
        assertThat(current.get("title").asString()).isEqualTo("Checkout returns 502");
        assertThat(current.get("version").asLong()).isEqualTo(1);
        assertThat(events(team.project())).isEqualTo(1);
    }

    @Test
    void explainsAndRefusesCloseUntilThePostmortemIsReviewed() {
        Team team = users.team();
        JsonNode incident = report(team);
        team.owner().patch(path(team, incident) + "/status", "{\"status\":\"INVESTIGATING\",\"version\":1}");
        HttpResponse<String> resolved = team.owner().patch(path(team, incident) + "/status",
                "{\"status\":\"RESOLVED\",\"version\":2}");

        JsonNode close = json(resolved).get("actions").get("transitions").get(1);
        assertThat(close.get("name").asString()).isEqualTo("CLOSE");
        assertThat(close.get("blockedBy").asString()).isEqualTo("POSTMORTEM_REVIEW_REQUIRED");
        assertError(team.owner().patch(path(team, incident) + "/status", "{\"status\":\"CLOSED\",\"version\":3}"), 409,
                "POSTMORTEM_REVIEW_REQUIRED");
        assertThat(json(team.owner().get(path(team, incident))).get("status").asString()).isEqualTo("RESOLVED");
        assertThat(events(team.project())).isEqualTo(3);

        HttpResponse<String> reopened = team.owner().patch(path(team, incident) + "/status",
                "{\"status\":\"INVESTIGATING\",\"version\":3,\"reason\":\"Errors are back\"}");
        assertThat(reopened.statusCode()).isEqualTo(200);
    }

    /** A different UUID whose lowest 60 bits, and so whose number, match the incident's. */
    private static UUID sameNumberAs(JsonNode incident) {
        UUID id = UUID.fromString(incident.get("id").asString());
        return new UUID(id.getMostSignificantBits() ^ 1, id.getLeastSignificantBits());
    }

    private JsonNode report(Team team) {
        HttpResponse<String> created = team.owner().post(team.incidents(), REPORT);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    private static String path(Team team, JsonNode incident) {
        return team.incidents() + "/" + incident.get("id").asString();
    }

    private long count(UUID project) {
        return jdbcClient.sql("SELECT count(*) FROM incident WHERE project_id = :project").param("project", project)
                .query(Long.class).single();
    }

    private long events(UUID project) {
        return jdbcClient.sql("""
                SELECT count(*) FROM incident_event e JOIN incident i ON i.id = e.incident_id
                WHERE i.project_id = :project
                """).param("project", project).query(Long.class).single();
    }
}
