package dev.xiaohanglyu.incidentcopilot.incident;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import ch.qos.logback.classic.Level;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.incident.repository.IncidentRepository;
import dev.xiaohanglyu.incidentcopilot.incident.service.IncidentManagement;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Incident management over real sessions: spec 008's API, access rules, and lifecycle.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class IncidentManagementIT {

    private static final FakeOidcProvider identityProvider = FakeOidcProvider
            .start(IncidentTestUsers.REGISTRATION_ID);
    private static final String REPORT = """
            {"title":"Checkout returns 502","description":"Customers cannot pay.","severity":"SEV2"}
            """;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private IncidentManagement incidentManagement;

    @Autowired
    private IncidentRepository incidentRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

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

    // Creating

    @Test
    void reportsAnOpenIncidentWithoutAnAffectedServiceOrTime() {
        Team team = users.team();

        HttpResponse<String> created = team.onCall().post(team.incidents(), REPORT);

        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        JsonNode incident = json(created);
        UUID id = UUID.fromString(incident.get("id").asString());
        assertThat(created.headers().firstValue("Location")).hasValueSatisfying(
                location -> assertThat(location).endsWith(team.incidents() + "/" + id));
        assertThat(id.version()).isEqualTo(7);
        assertThat(incident.get("incidentNumber").asString()).matches("INC-[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}");
        assertThat(incident.get("projectId").asString()).isEqualTo(team.project().toString());
        assertThat(incident.get("status").asString()).isEqualTo("OPEN");
        assertThat(incident.get("severity").asString()).isEqualTo("SEV2");
        assertThat(incident.get("affectedServices").isEmpty()).isTrue();
        assertThat(incident.get("occurredAt").isNull()).isTrue();
        assertThat(incident.get("version").asLong()).isEqualTo(1);
        assertThat(incident.get("createdBy").get("id").asString()).isEqualTo(team.onCall().id().toString());
        assertThat(incident.get("investigator").get("id").asString()).isEqualTo(team.onCall().id().toString());
        assertThat(incident.get("investigator").get("displayName").asString()).isEqualTo("On-call");
    }

    @Test
    void keepsTheNumberAssignmentStatusAndSingleCreationEventOnReload() {
        Team team = users.team();
        JsonNode created = json(team.owner().post(team.incidents(), """
                {"title":"Search is slow","description":"p99 above 3s","severity":"SEV3",
                 "affectedServices":["search-api"],"symptoms":"Timeouts","occurredAt":"2026-12-16T08:30:00Z",
                 "additionalContext":"After the index rebuild"}
                """));

        JsonNode reloaded = json(team.teammate().get(path(team, created)));
        JsonNode timeline = json(team.teammate().get(path(team, created) + "/timeline"));

        for (String field : List.of("id", "incidentNumber", "status", "version", "createdBy", "investigator",
                "affectedServices", "symptoms", "occurredAt", "additionalContext", "createdAt")) {
            assertThat(reloaded.get(field)).as(field).isEqualTo(created.get(field));
        }
        assertThat(reloaded.get("occurredAt").asString()).isEqualTo("2026-12-16T08:30:00Z");
        assertThat(timeline.get("totalElements").asLong()).isEqualTo(1);
        JsonNode event = timeline.get("content").get(0);
        assertThat(event.get("eventType").asString()).isEqualTo("CREATED");
        assertThat(event.get("version").asLong()).isEqualTo(1);
        assertThat(event.get("previousStatus").isNull()).isTrue();
        assertThat(event.get("newStatus").asString()).isEqualTo("OPEN");
        assertThat(event.get("actor").get("id").asString()).isEqualTo(team.owner().id().toString());
    }

    @Test
    void rejectsAnInvalidReportAndFieldsTheServerDerives() {
        Team team = users.team();

        assertError(team.owner().post(team.incidents(), "{\"title\":\"t\",\"severity\":\"SEV1\"}"), 400,
                "INVALID_REQUEST");
        assertError(team.owner().post(team.incidents(),
                "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\",\"status\":\"RESOLVED\"}"), 400,
                "INVALID_REQUEST");
        assertError(team.owner().post(team.incidents(), "{\"title\":\"t\",\"description\":\"d\",\"severity\":\"SEV1\","
                + "\"investigatorId\":\"" + team.teammate().id() + "\"}"), 400, "INVALID_REQUEST");
        assertError(team.owner().post(team.incidents(), "not json"), 400, "INVALID_REQUEST");
        assertThat(count(team.project())).isZero();
    }

    // Access

    @Test
    void refusesAnonymousCallersAndWritesWithoutTheCsrfToken() {
        Team team = users.team();
        JsonNode incident = report(team.owner(), team);
        TestBrowser anonymous = new TestBrowser(port, IncidentTestUsers.REGISTRATION_ID);

        assertError(anonymous.get(team.incidents()), 401, "UNAUTHENTICATED");
        assertError(anonymous.get(path(team, incident)), 401, "UNAUTHENTICATED");

        HttpResponse<String> withoutToken = team.owner().browser().sendJson("POST", team.incidents(), REPORT);
        assertThat(withoutToken.statusCode()).isEqualTo(403);
        HttpResponse<String> statusWithoutToken = team.owner().browser().sendJson("PATCH", path(team, incident)
                + "/status", "{\"status\":\"INVESTIGATING\",\"version\":1}");
        assertThat(statusWithoutToken.statusCode()).isEqualTo(403);
        assertThat(count(team.project())).isEqualTo(1);
        assertThat(json(team.owner().get(path(team, incident))).get("status").asString()).isEqualTo("OPEN");
    }

    @Test
    void showsAStakeholderWithoutAnIncidentGrantNoIncidents() {
        Team team = users.team();
        JsonNode incident = report(team.owner(), team);

        JsonNode page = json(team.stakeholder().get(team.incidents() + "?query=Checkout"));

        assertThat(page.get("totalElements").asLong()).isZero();
        assertThat(page.get("content").isEmpty()).isTrue();
        assertError(team.stakeholder().get(path(team, incident)), 403, "FORBIDDEN");
        assertError(team.stakeholder().get(path(team, incident) + "/timeline"), 403, "FORBIDDEN");
        String guessed = team.incidents() + "/" + UUID.randomUUID();
        assertError(team.stakeholder().get(guessed), 403, "FORBIDDEN");
        assertError(team.stakeholder().get(guessed + "/timeline"), 403, "FORBIDDEN");
        assertError(team.stakeholder().post(team.incidents(), REPORT), 403, "FORBIDDEN");
        assertError(team.stakeholder().patch(path(team, incident), "{\"version\":1,\"title\":\"x\"}"), 403,
                "FORBIDDEN");
        assertThat(count(team.project())).isEqualTo(1);
    }

    @Test
    void letsAnOnCallEngineerViewATeammatesIncidentButNotChangeIt() {
        Team team = users.team();
        JsonNode incident = report(team.teammate(), team);

        HttpResponse<String> viewed = team.onCall().get(path(team, incident));

        assertThat(viewed.statusCode()).isEqualTo(200);
        assertThat(json(viewed).get("actions").get("canEditDetails").asBoolean()).isFalse();
        assertThat(json(viewed).get("actions").get("transitions").isEmpty()).isTrue();
        assertThat(json(team.onCall().get(team.incidents())).get("totalElements").asLong()).isEqualTo(1);
        assertError(team.onCall().patch(path(team, incident) + "/status", "{\"status\":\"INVESTIGATING\",\"version\":1}"),
                403, "FORBIDDEN");
        assertError(team.onCall().patch(path(team, incident), "{\"version\":1,\"title\":\"Mine now\"}"), 403,
                "FORBIDDEN");
        assertThat(events(incident)).isEqualTo(1);
    }

    @Test
    void letsAProjectOwnerChangeStatusWithoutTakingOverTheInvestigation() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);

        JsonNode actions = json(team.secondOwner().get(path(team, incident))).get("actions");
        JsonNode changed = json(changeStatus(team.secondOwner(), team, incident, "INVESTIGATING", 1, null));

        assertThat(actions.get("transitions").get(0).get("name").asString()).isEqualTo("START_INVESTIGATION");
        assertThat(changed.get("status").asString()).isEqualTo("INVESTIGATING");
        assertThat(changed.get("investigator").get("id").asString()).isEqualTo(team.onCall().id().toString());
        assertThat(changed.get("createdBy").get("id").asString()).isEqualTo(team.onCall().id().toString());
        JsonNode event = json(team.onCall().get(path(team, incident) + "/timeline")).get("content").get(1);
        assertThat(event.get("actor").get("id").asString()).isEqualTo(team.secondOwner().id().toString());
    }

    @Test
    void holdsProjectBoundariesForEveryEndpoint() {
        Team team = users.team();
        Team other = users.team();
        JsonNode incident = report(team.owner(), team);
        String throughOther = other.incidents() + "/" + incident.get("id").asString();
        String status = "{\"status\":\"INVESTIGATING\",\"version\":1}";

        assertError(other.owner().get(throughOther), 404, "INCIDENT_NOT_FOUND");
        assertError(other.owner().get(throughOther + "/timeline"), 404, "INCIDENT_NOT_FOUND");
        assertError(other.owner().patch(throughOther, "{\"version\":1,\"title\":\"x\"}"), 404, "INCIDENT_NOT_FOUND");
        assertError(other.owner().patch(throughOther + "/status", status), 404, "INCIDENT_NOT_FOUND");
        assertThat(json(other.owner().get(other.incidents() + "?query=" + incident.get("incidentNumber").asString()))
                .get("totalElements").asLong()).isZero();

        for (String path : List.of(team.incidents(), path(team, incident), path(team, incident) + "/timeline")) {
            assertError(other.owner().get(path), 403, "FORBIDDEN");
        }
        assertError(other.owner().post(team.incidents(), REPORT), 403, "FORBIDDEN");
        assertError(other.owner().patch(path(team, incident) + "/status", status), 403, "FORBIDDEN");

        UUID unknownProject = UUID.randomUUID();
        assertError(other.owner().get("/api/v1/projects/" + unknownProject + "/incidents"), 403, "FORBIDDEN");
        assertError(team.admin().get("/api/v1/projects/" + unknownProject + "/incidents"), 404, "PROJECT_NOT_FOUND");
        assertError(team.admin().get(team.incidents() + "/" + UUID.randomUUID()), 404, "INCIDENT_NOT_FOUND");
        assertError(team.admin().get(team.incidents() + "/not-a-uuid"), 400, "INVALID_REQUEST");
        assertThat(json(team.owner().get(path(team, incident))).get("status").asString()).isEqualTo("OPEN");
    }

    @Test
    void keepsADisabledProjectReadOnlyForAdminsAndClosedToEveryoneElse() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        HttpResponse<String> disabled = team.admin().patch("/api/v1/projects/" + team.project() + "/status",
                "{\"status\":\"DISABLED\"}");
        assertThat(disabled.statusCode()).isEqualTo(204);

        assertThat(team.admin().get(team.incidents()).statusCode()).isEqualTo(200);
        JsonNode viewed = json(team.admin().get(path(team, incident)));
        assertThat(viewed.get("actions").get("transitions").isEmpty()).isTrue();
        assertThat(team.admin().get(path(team, incident) + "/timeline").statusCode()).isEqualTo(200);
        assertError(team.admin().post(team.incidents(), REPORT), 403, "FORBIDDEN");
        assertError(team.admin().patch(path(team, incident), "{\"version\":1,\"title\":\"x\"}"), 403, "FORBIDDEN");
        assertError(changeStatus(team.admin(), team, incident, "INVESTIGATING", 1, null), 403, "FORBIDDEN");

        for (Actor member : List.of(team.owner(), team.onCall(), team.stakeholder())) {
            assertError(member.get(team.incidents()), 403, "FORBIDDEN");
            assertError(member.get(path(team, incident)), 403, "FORBIDDEN");
            assertError(changeStatus(member, team, incident, "INVESTIGATING", 1, null), 403, "FORBIDDEN");
        }
        assertThat(events(incident)).isEqualTo(1);
    }

    @Test
    void stopsAccessOnTheNextRequestOnceTheMembershipIsRemoved() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        HttpResponse<String> removed = team.owner().browser().sendJson("DELETE",
                "/api/v1/projects/" + team.project() + "/members/" + team.onCall().id(), null,
                team.owner().csrfHeader(), team.owner().csrfToken());
        assertThat(removed.statusCode()).isEqualTo(204);

        assertError(team.onCall().get(path(team, incident)), 403, "FORBIDDEN");
        assertError(changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null), 403, "FORBIDDEN");
    }

    @Test
    void stopsAccessOnTheNextRequestOnceTheLastQualifyingRoleIsRemoved() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        assertThat(team.teammate().get(path(team, incident)).statusCode()).isEqualTo(200);

        HttpResponse<String> demoted = team.owner().browser().sendJson("PUT",
                "/api/v1/projects/" + team.project() + "/members/" + team.teammate().id() + "/roles",
                "{\"roles\":[\"STAKEHOLDER\"]}", team.owner().csrfHeader(), team.owner().csrfToken());
        assertThat(demoted.statusCode()).as(demoted.body()).isEqualTo(204);

        assertError(team.teammate().get(path(team, incident)), 403, "FORBIDDEN");
        assertError(team.teammate().get(path(team, incident) + "/timeline"), 403, "FORBIDDEN");
        assertThat(json(team.teammate().get(team.incidents())).get("totalElements").asLong()).isZero();
    }

    // Details

    @Test
    void correctsDetailsWithoutChangingIdentityAssignmentOrStatus() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);

        HttpResponse<String> edited = team.owner().patch(path(team, incident), """
                {"version":2,"title":"Checkout returns 503","severity":"SEV1","affectedServices":["checkout"],
                 "occurredAt":"2026-12-16T07:55:00Z"}
                """);

        assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
        JsonNode updated = json(edited);
        assertThat(updated.get("title").asString()).isEqualTo("Checkout returns 503");
        assertThat(updated.get("severity").asString()).isEqualTo("SEV1");
        assertThat(updated.get("description").asString()).isEqualTo("Customers cannot pay.");
        assertThat(updated.get("affectedServices").get(0).asString()).isEqualTo("checkout");
        assertThat(updated.get("version").asLong()).isEqualTo(3);
        for (String field : List.of("id", "incidentNumber", "projectId", "createdBy", "investigator", "createdAt")) {
            assertThat(updated.get(field)).as(field).isEqualTo(incident.get(field));
        }
        assertThat(updated.get("status").asString()).isEqualTo("INVESTIGATING");

        JsonNode event = json(team.onCall().get(path(team, incident) + "/timeline")).get("content").get(2);
        assertThat(event.get("eventType").asString()).isEqualTo("DETAILS_UPDATED");
        assertThat(event.get("version").asLong()).isEqualTo(3);
        assertThat(event.get("previousStatus").isNull()).isTrue();
        assertThat(event.get("newStatus").isNull()).isTrue();
        assertThat(event.get("actor").get("id").asString()).isEqualTo(team.owner().id().toString());
    }

    @Test
    void rejectsDetailEditsOnceResolvedOrClosed() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);
        changeStatus(team.onCall(), team, incident, "RESOLVED", 2, null);

        assertError(team.onCall().patch(path(team, incident), "{\"version\":3,\"title\":\"Late fix\"}"), 409,
                "INCIDENT_NOT_EDITABLE");
        assertThat(json(team.onCall().get(path(team, incident))).get("actions").get("canEditDetails").asBoolean())
                .isFalse();

        changeStatus(team.onCall(), team, incident, "CLOSED", 3, null);
        assertError(team.onCall().patch(path(team, incident), "{\"version\":4,\"title\":\"Late fix\"}"), 409,
                "INCIDENT_NOT_EDITABLE");
        assertThat(json(team.onCall().get(path(team, incident))).get("title").asString())
                .isEqualTo("Checkout returns 502");
        assertThat(events(incident)).isEqualTo(4);
    }

    @Test
    void rejectsAnInvalidDetailEditWithoutAWrite() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);

        for (String body : List.of("{\"version\":1}", "{\"version\":1,\"occurredAt\":\"yesterday\"}",
                "{\"version\":1,\"title\":\"New\",\"unknown\":\"x\"}", "{\"version\":\"1\",\"title\":\"New\"}",
                "{\"version\":1,\"title\":null}", "{\"version\":1,\"severity\":null}")) {
            assertError(team.onCall().patch(path(team, incident), body), 400, "INVALID_REQUEST");
        }

        JsonNode current = json(team.onCall().get(path(team, incident)));
        assertThat(current.get("title").asString()).isEqualTo("Checkout returns 502");
        assertThat(current.get("version").asLong()).isEqualTo(1);
        assertThat(events(incident)).isEqualTo(1);
    }

    @Test
    void rejectsMalformedInputBeforeLookingUpTheIncident() {
        Team team = users.team();
        String missing = team.incidents() + "/" + UUID.randomUUID();

        assertError(team.onCall().patch(missing, "{\"version\":1,\"occurredAt\":\"yesterday\"}"), 400,
                "INVALID_REQUEST");
        assertError(team.onCall().patch(missing + "/status", "{\"status\":\"RESOLVED\",\"version\":\"1\"}"), 400,
                "INVALID_REQUEST");
    }

    @Test
    void clearsOptionalDetailsAndKeepsOmittedOnes() {
        Team team = users.team();
        JsonNode incident = json(team.onCall().post(team.incidents(), """
                {"title":"Search is slow","description":"p99 above 3s","severity":"SEV3",
                 "affectedServices":["search-api"],"symptoms":"Timeouts","occurredAt":"2026-12-16T08:30:00Z",
                 "additionalContext":"After the index rebuild"}
                """));

        HttpResponse<String> edited = team.onCall().patch(path(team, incident), """
                {"version":1,"symptoms":"  ","occurredAt":null,"affectedServices":null}
                """);

        assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
        JsonNode updated = json(edited);
        assertThat(updated.get("symptoms").isNull()).isTrue();
        assertThat(updated.get("occurredAt").isNull()).isTrue();
        assertThat(updated.get("affectedServices").isEmpty()).isTrue();
        assertThat(updated.get("title").asString()).isEqualTo("Search is slow");
        assertThat(updated.get("severity").asString()).isEqualTo("SEV3");
        assertThat(updated.get("additionalContext").asString()).isEqualTo("After the index rebuild");
        assertThat(updated.get("version").asLong()).isEqualTo(2);
        assertThat(events(incident)).isEqualTo(2);
    }

    // Lifecycle

    @Test
    void walksTheWholeLifecycleWithoutAChatSessionOrRemediation() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);

        changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);
        JsonNode resolved = json(changeStatus(team.onCall(), team, incident, "RESOLVED", 2, "Rolled back the deploy"));

        assertThat(resolved.get("status").asString()).isEqualTo("RESOLVED");
        JsonNode transitions = resolved.get("actions").get("transitions");
        assertThat(transitions.get(0).get("name").asString()).isEqualTo("REOPEN");
        assertThat(transitions.get(0).get("isReasonRequired").asBoolean()).isTrue();
        assertThat(transitions.get(1).get("name").asString()).isEqualTo("CLOSE");
        assertThat(transitions.get(1).get("blockedBy").isNull()).isTrue();

        JsonNode closed = json(changeStatus(team.onCall(), team, incident, "CLOSED", 3, null));
        assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
        assertThat(closed.get("actions").get("transitions").isEmpty()).isTrue();
    }

    @Test
    void reopensOnlyWithAReasonAndKeepsEveryEarlierEvent() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);
        changeStatus(team.onCall(), team, incident, "RESOLVED", 2, null);

        assertError(changeStatus(team.onCall(), team, incident, "INVESTIGATING", 3, null), 400, "REASON_REQUIRED");
        assertError(changeStatus(team.onCall(), team, incident, "INVESTIGATING", 3, "   "), 400, "REASON_REQUIRED");
        assertThat(events(incident)).isEqualTo(3);

        JsonNode reopened = json(changeStatus(team.onCall(), team, incident, "INVESTIGATING", 3, "Errors are back"));
        assertThat(reopened.get("status").asString()).isEqualTo("INVESTIGATING");
        assertThat(reopened.get("id")).isEqualTo(incident.get("id"));
        assertThat(reopened.get("incidentNumber")).isEqualTo(incident.get("incidentNumber"));

        JsonNode timeline = json(team.owner().get(path(team, incident) + "/timeline"));
        List<String> entries = new ArrayList<>();
        timeline.get("content").forEach(event -> entries.add(event.get("version").asLong() + " "
                + event.get("eventType").asString() + " " + event.get("previousStatus").asString("-") + ">"
                + event.get("newStatus").asString("-") + " " + event.get("reason").asString("-")));
        assertThat(entries).containsExactly("1 CREATED ->OPEN -", "2 STATUS_CHANGED OPEN>INVESTIGATING -",
                "3 STATUS_CHANGED INVESTIGATING>RESOLVED -", "4 STATUS_CHANGED RESOLVED>INVESTIGATING Errors are back");
        timeline.get("content").forEach(event -> assertThat(event.get("createdAt").asString()).isNotBlank());
    }

    @Test
    void cancelsAnOpenFalseAlarmOnlyWithAReasonAndEndsItWithoutAPostmortem() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        JsonNode offered = json(team.onCall().get(path(team, incident))).get("actions").get("transitions");
        assertThat(offered.get(0).get("name").asString()).isEqualTo("START_INVESTIGATION");
        assertThat(offered.get(1).get("name").asString()).isEqualTo("CANCEL");
        assertThat(offered.get(1).get("targetStatus").asString()).isEqualTo("CANCELLED");
        assertThat(offered.get(1).get("isReasonRequired").asBoolean()).isTrue();

        assertError(changeStatus(team.onCall(), team, incident, "CANCELLED", 1, null), 400, "REASON_REQUIRED");
        assertError(changeStatus(team.onCall(), team, incident, "CANCELLED", 1, "  "), 400, "REASON_REQUIRED");
        assertThat(events(incident)).isEqualTo(1);

        JsonNode cancelled = json(changeStatus(team.onCall(), team, incident, "CANCELLED", 1, "False alarm: a test probe"));
        assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("version").asLong()).isEqualTo(2);
        assertThat(cancelled.get("incidentNumber")).isEqualTo(incident.get("incidentNumber"));
        assertThat(cancelled.get("actions").get("canEditDetails").asBoolean()).isFalse();
        assertThat(cancelled.get("actions").get("transitions").isEmpty()).isTrue();

        JsonNode event = json(team.owner().get(path(team, incident) + "/timeline")).get("content").get(1);
        assertThat(event.get("previousStatus").asString()).isEqualTo("OPEN");
        assertThat(event.get("newStatus").asString()).isEqualTo("CANCELLED");
        assertThat(event.get("reason").asString()).isEqualTo("False alarm: a test probe");

        assertError(team.onCall().patch(path(team, incident), "{\"version\":2,\"title\":\"Late fix\"}"), 409,
                "INCIDENT_NOT_EDITABLE");
        for (String target : List.of("OPEN", "INVESTIGATING", "RESOLVED", "CLOSED", "CANCELLED")) {
            assertError(changeStatus(team.onCall(), team, incident, target, 2, "Try again"), 409,
                    "INCIDENT_TRANSITION_NOT_ALLOWED");
        }
        assertThat(events(incident)).isEqualTo(2);
        assertThat(json(team.owner().get(team.incidents() + "?status=CANCELLED")).get("totalElements").asLong())
                .isEqualTo(1);
    }

    @Test
    void cancelsDuringAnInvestigationAndKeepsEveryEarlierEvent() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);
        JsonNode offered = json(team.onCall().get(path(team, incident))).get("actions").get("transitions");
        assertThat(offered.get(0).get("name").asString()).isEqualTo("CONFIRM_RESOLUTION");
        assertThat(offered.get(1).get("name").asString()).isEqualTo("CANCEL");

        JsonNode cancelled = json(changeStatus(team.owner(), team, incident, "CANCELLED", 2, "Duplicate of an earlier report"));

        assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("investigator").get("id").asString()).isEqualTo(team.onCall().id().toString());
        List<String> entries = new ArrayList<>();
        json(team.owner().get(path(team, incident) + "/timeline")).get("content").forEach(event -> entries.add(
                event.get("eventType").asString() + " " + event.get("newStatus").asString("-")));
        assertThat(entries).containsExactly("CREATED OPEN", "STATUS_CHANGED INVESTIGATING", "STATUS_CHANGED CANCELLED");
    }

    @Test
    void rejectsEveryUnlistedTransitionIncludingTheCurrentStatus() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);

        for (String target : List.of("OPEN", "RESOLVED", "CLOSED")) {
            assertError(changeStatus(team.onCall(), team, incident, target, 1, null), 409,
                    "INCIDENT_TRANSITION_NOT_ALLOWED");
        }
        changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);
        for (String target : List.of("OPEN", "INVESTIGATING", "CLOSED")) {
            assertError(changeStatus(team.onCall(), team, incident, target, 2, null), 409,
                    "INCIDENT_TRANSITION_NOT_ALLOWED");
        }
        changeStatus(team.onCall(), team, incident, "RESOLVED", 2, null);
        for (String target : List.of("OPEN", "RESOLVED", "CANCELLED")) {
            assertError(changeStatus(team.onCall(), team, incident, target, 3, "A real outage"), 409,
                    "INCIDENT_TRANSITION_NOT_ALLOWED");
        }
        changeStatus(team.onCall(), team, incident, "CLOSED", 3, null);
        for (String target : List.of("OPEN", "INVESTIGATING", "RESOLVED", "CLOSED", "CANCELLED")) {
            assertError(changeStatus(team.onCall(), team, incident, target, 4, "Try again"), 409,
                    "INCIDENT_TRANSITION_NOT_ALLOWED");
        }
        assertError(changeStatus(team.onCall(), team, incident, "DONE", 4, null), 400, "INVALID_REQUEST");
        assertThat(events(incident)).isEqualTo(4);
    }

    // Concurrency

    @Test
    void rejectsAStaleChangeWithoutTouchingTheIncidentOrItsHistory() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        team.onCall().patch(path(team, incident), "{\"version\":1,\"title\":\"Checkout returns 503\"}");

        assertError(team.owner().patch(path(team, incident), "{\"version\":1,\"title\":\"Older edit\"}"), 409,
                "INCIDENT_VERSION_CONFLICT");
        assertError(changeStatus(team.owner(), team, incident, "INVESTIGATING", 1, null), 409,
                "INCIDENT_VERSION_CONFLICT");

        JsonNode current = json(team.owner().get(path(team, incident)));
        assertThat(current.get("title").asString()).isEqualTo("Checkout returns 503");
        assertThat(current.get("status").asString()).isEqualTo("OPEN");
        assertThat(current.get("version").asLong()).isEqualTo(2);
        assertThat(events(incident)).isEqualTo(2);
    }

    @Test
    void letsOnlyOneOfTwoConcurrentChangesToTheSameVersionThrough() throws Exception {
        Team team = users.team();
        for (int round = 0; round < 5; round++) {
            JsonNode incident = report(team.onCall(), team);
            CountDownLatch start = new CountDownLatch(1);

            CompletableFuture<HttpResponse<String>> statusChange = CompletableFuture.supplyAsync(() -> {
                await(start);
                return changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);
            });
            CompletableFuture<HttpResponse<String>> detailEdit = CompletableFuture.supplyAsync(() -> {
                await(start);
                return team.owner().patch(path(team, incident), "{\"version\":1,\"severity\":\"SEV1\"}");
            });
            start.countDown();

            List<Integer> statuses = List.of(statusChange.get().statusCode(), detailEdit.get().statusCode());
            assertThat(statuses).as("round " + round).containsExactlyInAnyOrder(200, 409);
            assertThat(events(incident)).isEqualTo(2);
            assertThat(json(team.owner().get(path(team, incident))).get("version").asLong()).isEqualTo(2);
        }
    }

    @Test
    void refusesToChangeOrDeleteAnEvent() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        UUID id = UUID.fromString(incident.get("id").asString());

        assertThatThrownBy(() -> jdbcClient.sql("UPDATE incident_event SET reason = 'x' WHERE incident_id = :id")
                .param("id", id).update()).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcClient.sql("DELETE FROM incident_event WHERE incident_id = :id")
                .param("id", id).update()).isInstanceOf(DataAccessException.class);
        assertThat(events(incident)).isEqualTo(1);
    }

    @Test
    void refusesToStoreACancellationWithoutAReason() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        UUID id = UUID.fromString(incident.get("id").asString());

        assertThatThrownBy(() -> jdbcClient.sql("""
                INSERT INTO incident_event (incident_id, version, event_type, actor_id, previous_status, new_status)
                VALUES (:id, 2, 'STATUS_CHANGED', :actor, 'OPEN', 'CANCELLED')""")
                .param("id", id).param("actor", team.onCall().id()).update()).isInstanceOf(DataAccessException.class);
        assertThat(events(incident)).isEqualTo(1);
    }

    // Finding

    @Test
    void searchesAndFiltersVisibleIncidentsWithStablePagesAndTotals() {
        Team team = users.team();
        JsonNode first = report(team.onCall(), team, "Checkout 100% errors", "SEV1");
        JsonNode second = report(team.teammate(), team, "Checkout latency", "SEV2");
        report(team.onCall(), team, "Search latency", "SEV2");
        report(team.owner(), team, "Checkout_v2 timeouts", "SEV3");
        changeStatus(team.onCall(), team, first, "INVESTIGATING", 1, null);
        Team other = users.team();
        report(other.owner(), other, "Checkout in another project", "SEV1");

        assertThat(numbers(team.onCall(), team.incidents() + "?size=100")).hasSize(4);
        assertThat(titles(team.onCall(), team.incidents() + "?query=checkout")).containsExactly("Checkout_v2 timeouts",
                "Checkout latency", "Checkout 100% errors");
        assertThat(titles(team.onCall(), team.incidents() + "?query=100%25")).containsExactly("Checkout 100% errors");
        assertThat(titles(team.onCall(), team.incidents() + "?query=t_v")).containsExactly("Checkout_v2 timeouts");
        assertThat(titles(team.onCall(), team.incidents() + "?query="
                + second.get("incidentNumber").asString().toLowerCase())).containsExactly("Checkout latency");
        assertThat(titles(team.onCall(), team.incidents() + "?query=checkout&severity=SEV2"))
                .containsExactly("Checkout latency");
        assertThat(titles(team.onCall(), team.incidents() + "?status=INVESTIGATING")).containsExactly(
                "Checkout 100% errors");
        assertThat(titles(team.onCall(), team.incidents() + "?investigatorId=" + team.onCall().id() + "&severity=SEV2"))
                .containsExactly("Search latency");
        assertThat(titles(team.onCall(), team.incidents() + "?query=nothing-like-this")).isEmpty();

        JsonNode page0 = json(team.onCall().get(team.incidents() + "?query=checkout&size=2"));
        JsonNode page1 = json(team.onCall().get(team.incidents() + "?query=checkout&size=2&page=1"));
        assertThat(page0.get("totalElements").asLong()).isEqualTo(3);
        assertThat(page0.get("totalPages").asInt()).isEqualTo(2);
        assertThat(page0.get("content")).hasSize(2);
        assertThat(page1.get("content")).hasSize(1);
        assertThat(page1.get("content").get(0).get("title").asString()).isEqualTo("Checkout 100% errors");
        assertThat(page1.get("content").get(0).get("investigator").get("id").asString())
                .isEqualTo(team.onCall().id().toString());

        for (String query : List.of("?size=101", "?page=-1", "?status=open", "?severity=SEV9", "?investigatorId=me",
                "?sort=title")) {
            assertError(team.onCall().get(team.incidents() + query), 400, "INVALID_REQUEST");
        }
    }

    @Test
    void returnsAnEmptyPageWithFilteredTotalsPastTheLastMatch() {
        Team team = users.team();
        report(team.onCall(), team, "Checkout latency", "SEV2");
        report(team.onCall(), team, "Checkout errors", "SEV2");
        report(team.onCall(), team, "Checkout timeouts", "SEV3");

        JsonNode page = json(team.onCall().get(team.incidents() + "?query=checkout&severity=SEV2&page=5&size=1"));

        assertThat(page.get("content").size()).isZero();
        assertThat(page.get("page").asInt()).isEqualTo(5);
        assertThat(page.get("totalElements").asLong()).isEqualTo(2);
        assertThat(page.get("totalPages").asInt()).isEqualTo(2);
    }

    @Test
    void checksListQueriesBeforeTheProjectAndIncidentAccess() {
        Team team = users.team();
        Team other = users.team();
        JsonNode incident = report(team.onCall(), team);
        String unknownProject = "/api/v1/projects/" + UUID.randomUUID() + "/incidents";

        assertError(team.admin().get(unknownProject + "?size=101"), 400, "INVALID_REQUEST");
        assertError(other.owner().get(team.incidents() + "?size=101"), 400, "INVALID_REQUEST");
        assertError(team.owner().get(team.incidents() + "/" + UUID.randomUUID() + "/timeline?size=0"), 400,
                "INVALID_REQUEST");
        assertError(other.owner().get(path(team, incident) + "/timeline?size=0"), 400, "INVALID_REQUEST");
    }

    @Test
    void pagesTheTimelineInVersionOrder() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        changeStatus(team.onCall(), team, incident, "INVESTIGATING", 1, null);
        changeStatus(team.onCall(), team, incident, "RESOLVED", 2, null);

        JsonNode page1 = json(team.owner().get(path(team, incident) + "/timeline?size=2&page=1"));

        assertThat(page1.get("totalElements").asLong()).isEqualTo(3);
        assertThat(page1.get("content").get(0).get("version").asLong()).isEqualTo(3);
        assertError(team.owner().get(path(team, incident) + "/timeline?size=0"), 400, "INVALID_REQUEST");
    }

    // Logging

    @Test
    void logsTheReportAndEachStatusChangeWithItsIncidentAndStatuses() {
        Team team = users.team();

        try (LogCapture logs = LogCapture.begin()) {
            JsonNode incident = report(team.onCall(), team);
            assertThat(changeStatus(team.owner(), team, incident, "INVESTIGATING", 1, null).statusCode())
                    .isEqualTo(200);

            String ids = " projectId=" + team.project() + " incidentId=" + incident.get("id").asString();
            String byOwner = "actorId=" + team.owner().id() + ids;
            assertThat(logs.messages(Level.INFO, "actorId=")).containsExactly(
                    "Incident reported: actorId=" + team.onCall().id() + ids + " newStatus=OPEN",
                    "Incident status changed: " + byOwner + " previousStatus=OPEN newStatus=INVESTIGATING");
            assertThat(logs.messages(Level.DEBUG, "Incident status change")).containsExactly(
                    "Incident status change started: " + byOwner,
                    "Incident status change finished: " + byOwner + " outcome=COMMITTED");
        }
    }

    @Test
    void logsNoCommittedChangeForARejectedOrRolledBackStatusChange() {
        Team team = users.team();
        JsonNode incident = report(team.onCall(), team);
        UUID incidentId = UUID.fromString(incident.get("id").asString());

        try (LogCapture logs = LogCapture.begin()) {
            assertError(changeStatus(team.owner(), team, incident, "INVESTIGATING", 7, null), 409,
                    "INCIDENT_VERSION_CONFLICT");
            transactionTemplate.executeWithoutResult(transaction -> {
                incidentManagement.startInvestigationByFirstMessage(team.onCall().id(),
                        incidentRepository.find(team.project(), incidentId).orElseThrow());
                transaction.setRollbackOnly();
            });

            assertThat(json(team.owner().get(path(team, incident))).get("status").asString()).isEqualTo("OPEN");
            assertThat(logs.messages(Level.INFO, "actorId=")).isEmpty();
            assertThat(logs.messages(Level.DEBUG, "Incident status change finished")).hasSize(2)
                    .allSatisfy(message -> assertThat(message).endsWith("outcome=ROLLED_BACK"));
        }
    }

    @Test
    void keepsIncidentTextAndReasonsOutOfTheLog() {
        Team team = users.team();
        String title = "title-marker-" + UUID.randomUUID();
        String symptoms = "symptoms-marker-" + UUID.randomUUID();
        String reason = "reason-marker-" + UUID.randomUUID();

        try (LogCapture logs = LogCapture.begin()) {
            JsonNode incident = report(team.onCall(), team, title, "SEV2");
            assertThat(team.onCall().patch(path(team, incident),
                    "{\"version\":1,\"symptoms\":\"" + symptoms + "\"}").statusCode()).isEqualTo(200);
            assertError(changeStatus(team.onCall(), team, incident, "CANCELLED", 1, reason), 409,
                    "INCIDENT_VERSION_CONFLICT");
            assertError(team.onCall().patch(path(team, incident),
                    "{\"version\":1,\"symptoms\":\"" + symptoms + "\"}"), 409, "INCIDENT_VERSION_CONFLICT");
            assertThat(changeStatus(team.onCall(), team, incident, "CANCELLED", 2, reason).statusCode())
                    .isEqualTo(200);

            assertThat(logs.messages(Level.DEBUG, "outcome=COMMITTED")).hasSize(3);
            assertThat(logs.messages(Level.DEBUG, "outcome=ROLLED_BACK")).hasSize(2);
            assertThat(logs.text()).doesNotContain(title, symptoms, reason, "Customers cannot pay.");
        }
    }

    private static JsonNode report(Actor actor, Team team) {
        return report(actor, team, "Checkout returns 502", "SEV2");
    }

    private static JsonNode report(Actor actor, Team team, String title, String severity) {
        HttpResponse<String> created = actor.post(team.incidents(),
                "{\"title\":\"" + title + "\",\"description\":\"Customers cannot pay.\",\"severity\":\"" + severity
                        + "\"}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    private static HttpResponse<String> changeStatus(Actor actor, Team team, JsonNode incident, String status,
            long version, String reason) {
        String body = "{\"status\":\"" + status + "\",\"version\":" + version
                + (reason == null ? "" : ",\"reason\":\"" + reason + "\"") + "}";
        return actor.patch(path(team, incident) + "/status", body);
    }

    private static String path(Team team, JsonNode incident) {
        return team.incidents() + "/" + incident.get("id").asString();
    }

    private static List<String> titles(Actor actor, String path) {
        HttpResponse<String> response = actor.get(path);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        List<String> titles = new ArrayList<>();
        json(response).get("content").forEach(incident -> titles.add(incident.get("title").asString()));
        return titles;
    }

    private static List<String> numbers(Actor actor, String path) {
        List<String> numbers = new ArrayList<>();
        json(actor.get(path)).get("content").forEach(incident -> numbers.add(incident.get("incidentNumber").asString()));
        return numbers;
    }

    private long count(UUID project) {
        return jdbcClient.sql("SELECT count(*) FROM incident WHERE project_id = :project").param("project", project)
                .query(Long.class).single();
    }

    private long events(JsonNode incident) {
        return jdbcClient.sql("SELECT count(*) FROM incident_event WHERE incident_id = :id")
                .param("id", UUID.fromString(incident.get("id").asString())).query(Long.class).single();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
