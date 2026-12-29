package dev.xiaohanglyu.incidentcopilot.investigation;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.Reply;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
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

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.JSON;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Investigation session management (spec 010) over real sessions, against a controlled
 * provider that records every request: no session operation may call it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
@ExtendWith(OutputCaptureExtension.class)
class InvestigationSessionsIT {

    private static final FakeOidcProvider identityProvider = FakeOidcProvider
            .start(IncidentTestUsers.REGISTRATION_ID);
    private static final FakeModelProvider modelProvider = FakeModelProvider.start();
    private static final String MODEL = "controlled-chat";
    private static final String OTHER_MODEL = "controlled-other";
    private static final String RETIRED_MODEL = "controlled-retired";
    private static final String REPORT = """
            {"title":"Checkout requests time out","description":"Customers cannot pay.","severity":"SEV2"}
            """;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    private IncidentTestUsers users;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
        registry.add("incident-copilot.ai.invocation.timeout", () -> "2s");

        String controlled = "incident-copilot.ai.providers[0]";
        registry.add(controlled + ".id", () -> "controlled");
        registry.add(controlled + ".name", () -> "Controlled");
        registry.add(controlled + ".type", () -> "OPENAI_COMPATIBLE");
        registry.add(controlled + ".base-url", modelProvider::baseUrl);
        model(registry, controlled + ".models[0]", MODEL, "fake-chat-v1", true);
        model(registry, controlled + ".models[1]", OTHER_MODEL, "fake-chat-v2", true);
        model(registry, controlled + ".models[2]", RETIRED_MODEL, "fake-chat-v0", false);
    }

    private static void model(DynamicPropertyRegistry registry, String prefix, String id, String name,
            boolean enabled) {
        registry.add(prefix + ".id", () -> id);
        registry.add(prefix + ".name", () -> name);
        registry.add(prefix + ".display-name", () -> "Controlled " + name);
        registry.add(prefix + ".context-window", () -> "8192");
        registry.add(prefix + ".max-output-tokens", () -> "512");
        registry.add(prefix + ".tokenizer", () -> "fake-tokenizer");
        registry.add(prefix + ".enabled", () -> String.valueOf(enabled));
    }

    @BeforeEach
    void createUsers() {
        users = new IncidentTestUsers(port, identityProvider, jdbcClient);
    }

    @AfterEach
    void resetProviders() {
        identityProvider.reset();
        modelProvider.reset();
    }

    @AfterAll
    static void stopProviders() {
        identityProvider.close();
        modelProvider.close();
    }

    // Creating and listing

    @Test
    void keepsTheDefaultConversationFromTheFirstSendAndListsItWithNewChats() {
        Team team = users.team();
        JsonNode incident = report(team);
        sendFirst(team, incident, "Why slow?");
        JsonNode original = json(team.onCall().get(sessions(team, incident) + "/default"));

        JsonNode added = created(team.onCall().post(sessions(team, incident), newChat(OTHER_MODEL, null)));

        JsonNode page = json(team.onCall().get(sessions(team, incident)));
        assertThat(page.get("totalElements").asLong()).isEqualTo(2);
        assertThat(ids(page)).containsExactly(added.get("id").asString(), original.get("id").asString());
        JsonNode reopened = json(team.onCall().get(session(team, incident, original)));
        assertThat(reopened.get("isDefault").asBoolean()).isTrue();
        assertThat(reopened.get("title").asString()).isEqualTo("Investigation");
        assertThat(json(team.onCall().get(messages(team, incident, original))).get("totalElements").asLong())
                .isEqualTo(2);
        assertThat(added.get("isDefault").asBoolean()).isFalse();
    }

    @Test
    void createsDistinctEmptySessionsWithoutCallingAModelOrChangingTheIncident() {
        Team team = users.team();
        JsonNode incident = startManually(team);

        HttpResponse<String> first = team.onCall().post(sessions(team, incident), newChat(MODEL, null));
        JsonNode one = created(first);
        JsonNode two = created(team.onCall().post(sessions(team, incident), newChat(OTHER_MODEL, "  Lock waits  ")));

        assertThat(first.headers().firstValue("X-Request-ID")).isPresent();
        assertThat(one.propertyNames()).containsExactlyInAnyOrder("id", "incidentId", "title", "isDefault",
                "modelId", "modelAvailable", "createdBy", "createdAt", "updatedAt", "version");
        assertThat(one.get("id")).isNotEqualTo(two.get("id"));
        assertThat(one.get("title").asString()).isEqualTo("New Chat");
        assertThat(one.get("isDefault").asBoolean()).as("the first session is the default").isTrue();
        assertThat(two.get("title").asString()).isEqualTo("Lock waits");
        assertThat(two.get("isDefault").asBoolean()).isFalse();
        assertThat(two.get("modelId").asString()).isEqualTo(OTHER_MODEL);
        assertThat(two.get("version").asLong()).isEqualTo(1);
        assertThat(json(team.onCall().get(messages(team, incident, two))).get("totalElements").asLong()).isZero();
        assertThat(json(team.onCall().get(sessions(team, incident) + "/default")).get("id")).isEqualTo(one.get("id"));
        assertThat(json(team.onCall().get(path(team, incident))).get("version").asLong()).isEqualTo(2);
        assertThat(modelProvider.requests()).isEmpty();
    }

    @Test
    void sendsANewChatsFirstPromptWithoutAnyOtherSessionsMessages() {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new Reply(List.of("The pool."), Duration.ZERO));
        sendFirst(team, incident, "Why slow?");
        JsonNode fresh = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Locks")));
        modelProvider.reset();

        HttpResponse<String> sent = sendFollowUp(team, incident, fresh, "Any lock waits?", 1);

        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat(turns(modelProvider.requests().getFirst().body())).containsExactly("user:Any lock waits?");
    }

    @Test
    void sendsInOneSessionWhileAnotherWaitsForItsReply() {
        Team team = users.team();
        JsonNode incident = report(team);
        sendFirst(team, incident, "Why slow?");
        JsonNode waiting = json(team.onCall().get(sessions(team, incident) + "/default"));
        JsonNode other = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Other")));
        insertPendingPair(waiting);

        assertError(sendFollowUp(team, incident, waiting, "Anyone there?", 1), 409, "REPLY_PENDING");
        HttpResponse<String> sent = sendFollowUp(team, incident, other, "Any lock waits?", 1);

        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat(json(team.onCall().get(messages(team, incident, waiting))).get("content").get(0).get("status")
                .asString()).as("still waiting").isEqualTo("PENDING");
    }

    // Editing

    @Test
    void renamesAChatIncludingTheDefaultWithoutChangingItsModelOrTheIncident() {
        Team team = users.team();
        JsonNode incident = report(team);
        sendFirst(team, incident, "Why slow?");
        JsonNode original = json(team.onCall().get(sessions(team, incident) + "/default"));

        HttpResponse<String> renamed = team.onCall().patch(session(team, incident, original),
                "{\"version\":1,\"title\":\" Pool exhaustion \"}");

        assertThat(renamed.statusCode()).as(renamed.body()).isEqualTo(200);
        JsonNode reloaded = json(team.onCall().get(session(team, incident, original)));
        assertThat(reloaded.get("title").asString()).isEqualTo("Pool exhaustion");
        assertThat(reloaded.get("modelId").asString()).isEqualTo(MODEL);
        assertThat(reloaded.get("version").asLong()).isEqualTo(2);
        assertThat(json(team.onCall().get(path(team, incident))).get("version").asLong()).isEqualTo(2);
        assertError(team.onCall().patch(session(team, incident, original), "{\"version\":1,\"title\":\"Stale\"}"),
                409, "INVESTIGATION_SESSION_VERSION_CONFLICT");
        assertThat(json(team.onCall().get(session(team, incident, original))).get("title").asString())
                .isEqualTo("Pool exhaustion");
    }

    @Test
    void switchesTheModelForLaterTurnsOnlyAndLeavesOtherSessionsAlone() {
        Team team = users.team();
        JsonNode incident = report(team);
        sendFirst(team, incident, "Why slow?");
        JsonNode original = json(team.onCall().get(sessions(team, incident) + "/default"));
        JsonNode other = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Other")));

        HttpResponse<String> changed = team.onCall().patch(session(team, incident, original),
                "{\"version\":1,\"modelId\":\"" + OTHER_MODEL + "\"}");
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
        assertThat(json(changed).get("modelId").asString()).isEqualTo(OTHER_MODEL);
        modelProvider.reset();

        assertThat(sendFollowUp(team, incident, original, "And now?", 2).statusCode()).isEqualTo(200);

        assertThat(modelProvider.requests().getFirst().body().get("model").asString()).isEqualTo("fake-chat-v2");
        List<String> labels = new ArrayList<>();
        json(team.onCall().get(messages(team, incident, original))).get("content").forEach(message -> labels.add(
                message.get("role").asString() + ":" + message.get("modelId").asString(null)));
        assertThat(labels).containsExactly("ASSISTANT:" + OTHER_MODEL, "USER:null", "ASSISTANT:" + MODEL, "USER:null");
        assertThat(turns(modelProvider.requests().getFirst().body())).hasSize(3);
        assertThat(json(team.onCall().get(session(team, incident, other))).get("modelId").asString())
                .isEqualTo(MODEL);
    }

    @Test
    void neverLetsAStaleSendReachTheReplacementModel() {
        Team team = users.team();
        JsonNode incident = report(team);
        sendFirst(team, incident, "Why slow?");
        JsonNode original = json(team.onCall().get(sessions(team, incident) + "/default"));
        team.onCall().patch(session(team, incident, original), "{\"version\":1,\"modelId\":\"" + OTHER_MODEL + "\"}");
        modelProvider.reset();

        assertError(sendFollowUp(team, incident, original, "Seen before the change", 1), 409,
                "INVESTIGATION_SESSION_VERSION_CONFLICT");
        assertThat(modelProvider.requests()).isEmpty();
    }

    @Test
    void refusesAModelChangeWhileAReplyIsPendingButAllowsARename() {
        Team team = users.team();
        JsonNode incident = report(team);
        sendFirst(team, incident, "Why slow?");
        JsonNode original = json(team.onCall().get(sessions(team, incident) + "/default"));
        insertPendingPair(original);

        assertError(team.onCall().patch(session(team, incident, original),
                "{\"version\":1,\"modelId\":\"" + OTHER_MODEL + "\"}"), 409, "REPLY_PENDING");
        assertThat(json(team.onCall().get(session(team, incident, original))).get("modelId").asString())
                .isEqualTo(MODEL);
        assertThat(team.onCall().patch(session(team, incident, original), "{\"version\":1,\"title\":\"Renamed\"}")
                .statusCode()).isEqualTo(200);
    }

    @Test
    void validatesTheModelOnCreationAndChangeAndKeepsUnavailableSessionsReadable() {
        Team team = users.team();
        JsonNode incident = startManually(team);

        assertError(team.onCall().post(sessions(team, incident), newChat("unknown-chat", null)), 404,
                "MODEL_NOT_FOUND");
        assertError(team.onCall().post(sessions(team, incident), newChat(RETIRED_MODEL, null)), 409,
                "MODEL_UNAVAILABLE");
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, null)));
        assertError(team.onCall().patch(session(team, incident, chat), "{\"version\":1,\"modelId\":\"unknown-chat\"}"),
                404, "MODEL_NOT_FOUND");
        assertError(team.onCall().patch(session(team, incident, chat),
                "{\"version\":1,\"modelId\":\"" + RETIRED_MODEL + "\"}"), 409, "MODEL_UNAVAILABLE");
        assertThat(modelProvider.requests()).isEmpty();

        // As when the registry no longer has the model at all.
        jdbcClient.sql("UPDATE investigation_session SET model_id = 'removed-model' WHERE id = :id")
                .param("id", UUID.fromString(chat.get("id").asString())).update();
        JsonNode listed = json(team.onCall().get(sessions(team, incident))).get("content").get(0);
        assertThat(listed.get("modelId").asString()).isEqualTo("removed-model");
        assertThat(listed.get("modelAvailable").asBoolean()).isFalse();
        assertThat(team.onCall().get(messages(team, incident, chat)).statusCode()).isEqualTo(200);
        assertThat(team.onCall().patch(session(team, incident, chat), "{\"version\":1,\"modelId\":\"" + MODEL + "\"}")
                .statusCode()).as("a replacement").isEqualTo(200);
    }

    @Test
    void rejectsMalformedEditsAndPages() {
        Team team = users.team();
        JsonNode incident = startManually(team);
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, null)));
        String path = session(team, incident, chat);

        for (String body : List.of("{\"version\":1}", "{\"version\":1,\"title\":\"A\",\"modelId\":\"" + MODEL + "\"}",
                "{\"version\":1,\"title\":\"   \"}", "{\"version\":1,\"title\":\"" + "x".repeat(121) + "\"}",
                "{\"version\":1,\"title\":\"Two\\nlines\"}", "{\"title\":\"No version\"}",
                "{\"version\":1,\"title\":\"A\",\"isDefault\":true}")) {
            assertError(team.onCall().patch(path, body), 400, "INVALID_REQUEST");
        }
        for (String body : List.of("{}", "{\"modelId\":\" \"}", "{\"modelId\":\"" + MODEL + "\",\"title\":\"\"}",
                "{\"modelId\":\"" + MODEL + "\",\"incidentId\":\"x\"}")) {
            assertError(team.onCall().post(sessions(team, incident), body), 400, "INVALID_REQUEST");
        }
        assertError(team.onCall().get(sessions(team, incident) + "?size=101"), 400, "INVALID_REQUEST");
        assertError(team.onCall().get(sessions(team, incident) + "?page=-1"), 400, "INVALID_REQUEST");
        assertThat(json(team.onCall().get(path)).get("version").asLong()).isEqualTo(1);
    }

    // Access

    @Test
    void letsOwnersAndAdminsReadTeammatesChatsButOnlyTheInvestigatorChangeThem() {
        Team team = users.team();
        JsonNode incident = startManually(team);
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Mine")));

        for (Actor reader : List.of(team.owner(), team.admin())) {
            assertThat(json(reader.get(sessions(team, incident))).get("totalElements").asLong()).isEqualTo(1);
            assertThat(json(reader.get(session(team, incident, chat))).get("title").asString()).isEqualTo("Mine");
            assertError(reader.patch(session(team, incident, chat), "{\"version\":1,\"title\":\"Theirs\"}"), 403,
                    "FORBIDDEN");
            assertError(reader.post(sessions(team, incident), newChat(MODEL, null)), 403, "FORBIDDEN");
        }
        for (Actor outsider : List.of(team.teammate(), team.stakeholder())) {
            HttpResponse<String> listed = outsider.get(sessions(team, incident));
            assertError(listed, 403, "FORBIDDEN");
            assertThat(listed.body()).doesNotContain("Mine");
            assertError(outsider.get(session(team, incident, chat)), 403, "FORBIDDEN");
        }
        assertThat(json(team.onCall().get(session(team, incident, chat))).get("title").asString()).isEqualTo("Mine");
    }

    @Test
    void stopsReadingSessionsOnTheNextRequestOnceTheLastRoleIsRemoved() {
        Team team = users.team();
        JsonNode incident = startManually(team);
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Mine")));
        assertThat(team.owner().get(sessions(team, incident)).statusCode()).isEqualTo(200);

        HttpResponse<String> removed = team.admin().browser().sendJson("DELETE",
                "/api/v1/projects/" + team.project() + "/members/" + team.owner().id(), null,
                team.admin().csrfHeader(), team.admin().csrfToken());
        assertThat(removed.statusCode()).as(removed.body()).isEqualTo(204);

        assertError(team.owner().get(sessions(team, incident)), 403, "FORBIDDEN");
        assertError(team.owner().get(messages(team, incident, chat)), 403, "FORBIDDEN");
    }

    @Test
    void checksListQueriesBeforeTheIncidentAndSessionAccess() {
        Team team = users.team();
        JsonNode incident = startManually(team);
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Mine")));
        String unknownIncident = team.incidents() + "/" + UUID.randomUUID() + "/investigation-sessions";
        String unknownSession = sessions(team, incident) + "/" + UUID.randomUUID() + "/messages";

        assertError(team.onCall().get(unknownIncident + "?size=101"), 400, "INVALID_REQUEST");
        assertError(team.stakeholder().get(sessions(team, incident) + "?size=101"), 400, "INVALID_REQUEST");
        assertError(team.onCall().get(unknownSession + "?page=-1"), 400, "INVALID_REQUEST");
        assertError(team.stakeholder().get(messages(team, incident, chat) + "?page=-1"), 400, "INVALID_REQUEST");
    }

    @Test
    void neverResolvesASessionThroughAnotherIncident() {
        Team team = users.team();
        JsonNode incident = startManually(team);
        JsonNode other = startManually(team);
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Mine")));

        assertError(team.onCall().get(session(team, other, chat)), 404, "INVESTIGATION_SESSION_NOT_FOUND");
        assertError(team.onCall().patch(session(team, other, chat), "{\"version\":1,\"title\":\"Moved\"}"), 404,
                "INVESTIGATION_SESSION_NOT_FOUND");
        assertThat(json(team.onCall().get(sessions(team, other))).get("totalElements").asLong()).isZero();
        assertThat(json(team.onCall().get(session(team, incident, chat))).get("title").asString()).isEqualTo("Mine");
    }

    @Test
    void refusesAnonymousCallersAndWritesWithoutTheCsrfToken() {
        Team team = users.team();
        JsonNode incident = startManually(team);
        TestBrowser anonymous = new TestBrowser(port, IncidentTestUsers.REGISTRATION_ID);

        assertError(anonymous.get(sessions(team, incident)), 401, "UNAUTHENTICATED");
        HttpResponse<String> withoutToken = team.onCall().browser().sendJson("POST", sessions(team, incident),
                newChat(MODEL, null));
        assertThat(withoutToken.statusCode()).isEqualTo(403);
        assertThat(json(team.onCall().get(sessions(team, incident))).get("totalElements").asLong()).isZero();
    }

    @Test
    void keepsADisabledProjectsSessionsReadableToAdminsOnly() {
        Team team = users.team();
        JsonNode incident = startManually(team);
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Mine")));
        team.admin().patch("/api/v1/projects/" + team.project() + "/status", "{\"status\":\"DISABLED\"}");

        assertThat(team.admin().get(session(team, incident, chat)).statusCode()).isEqualTo(200);
        assertError(team.onCall().get(sessions(team, incident)), 403, "FORBIDDEN");
        assertError(team.onCall().patch(session(team, incident, chat), "{\"version\":1,\"title\":\"x\"}"), 403,
                "FORBIDDEN");
    }

    // Lifecycle

    @Test
    void refusesEditsOutsideAnActiveInvestigationAndRestoresThemAfterReopen() {
        Team team = users.team();
        JsonNode open = report(team);
        assertError(team.onCall().post(sessions(team, open), newChat(MODEL, null)), 409, "INVESTIGATION_NOT_ACTIVE");
        assertThat(json(team.onCall().get(sessions(team, open))).get("totalElements").asLong()).isZero();

        JsonNode incident = startManually(team);
        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, "Mine")));
        changeStatus(team, incident, "RESOLVED", 2, null);
        assertError(team.onCall().patch(session(team, incident, chat), "{\"version\":1,\"title\":\"Late\"}"), 409,
                "INVESTIGATION_NOT_ACTIVE");
        assertError(team.onCall().patch(session(team, incident, chat),
                "{\"version\":1,\"modelId\":\"" + OTHER_MODEL + "\"}"), 409, "INVESTIGATION_NOT_ACTIVE");
        assertError(team.onCall().post(sessions(team, incident), newChat(MODEL, null)), 409,
                "INVESTIGATION_NOT_ACTIVE");
        assertThat(json(team.onCall().get(sessions(team, incident))).get("totalElements").asLong())
                .as("still readable").isEqualTo(1);

        changeStatus(team, incident, "INVESTIGATING", 3, "Errors are back");
        assertThat(team.onCall().patch(session(team, incident, chat), "{\"version\":1,\"title\":\"Back\"}")
                .statusCode()).isEqualTo(200);

        changeStatus(team, incident, "RESOLVED", 4, null);
        changeStatus(team, incident, "CLOSED", 5, null);
        assertError(team.onCall().patch(session(team, incident, chat), "{\"version\":2,\"title\":\"Closed\"}"), 409,
                "INVESTIGATION_NOT_ACTIVE");

        JsonNode cancelled = startManually(team);
        JsonNode doomed = created(team.onCall().post(sessions(team, cancelled), newChat(MODEL, null)));
        changeStatus(team, cancelled, "CANCELLED", 2, "False alarm");
        assertError(team.onCall().patch(session(team, cancelled, doomed), "{\"version\":1,\"title\":\"x\"}"), 409,
                "INVESTIGATION_NOT_ACTIVE");
        assertThat(modelProvider.requests()).isEmpty();
    }

    @Test
    void logsSessionChangesWithoutTitles(CapturedOutput output) {
        Team team = users.team();
        JsonNode incident = startManually(team);
        String title = "secret-title-" + UUID.randomUUID();

        JsonNode chat = created(team.onCall().post(sessions(team, incident), newChat(MODEL, title)));
        team.onCall().patch(session(team, incident, chat), "{\"version\":1,\"title\":\"" + title + "-2\"}");

        assertThat(output.getOut()).contains("Investigation session created: sessionId=" + chat.get("id").asString(),
                "Investigation session updated: sessionId=" + chat.get("id").asString()).doesNotContain(title);
    }

    // Helpers

    private JsonNode report(Team team) {
        HttpResponse<String> created = team.onCall().post(team.incidents(), REPORT);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    /** An incident the on-call engineer started by hand, at version 2, with no session. */
    private JsonNode startManually(Team team) {
        JsonNode incident = report(team);
        changeStatus(team, incident, "INVESTIGATING", 1, null);
        return incident;
    }

    private void sendFirst(Team team, JsonNode incident, String prompt) {
        HttpResponse<String> sent = team.onCall().post(sessions(team, incident) + "/default/messages",
                JSON.createObjectNode().put("modelId", MODEL).put("prompt", prompt).put("incidentVersion", 1)
                        .toString());
        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
    }

    private static HttpResponse<String> sendFollowUp(Team team, JsonNode incident, JsonNode session, String prompt,
            long version) {
        return team.onCall().post(messages(team, incident, session),
                JSON.createObjectNode().put("prompt", prompt).put("version", version).toString());
    }

    /** A second prompt in the session, whose reply has not finished. */
    private void insertPendingPair(JsonNode session) {
        jdbcClient.sql("""
                INSERT INTO investigation_message (session_id, sequence, role, content, status, model_id, created_at,
                                                   updated_at)
                VALUES (:id, 3, 'USER', 'Waiting', 'COMPLETE', NULL, now(), now()),
                       (:id, 4, 'ASSISTANT', 'Half', 'PENDING', 'controlled-chat', now(), now())
                """).param("id", UUID.fromString(session.get("id").asString())).update();
    }

    private static JsonNode created(HttpResponse<String> response) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return json(response);
    }

    private static String newChat(String modelId, String title) {
        var body = JSON.createObjectNode().put("modelId", modelId);
        if (title != null) {
            body.put("title", title);
        }
        return body.toString();
    }

    private static String path(Team team, JsonNode incident) {
        return team.incidents() + "/" + incident.get("id").asString();
    }

    private static String sessions(Team team, JsonNode incident) {
        return path(team, incident) + "/investigation-sessions";
    }

    private static String session(Team team, JsonNode incident, JsonNode session) {
        return sessions(team, incident) + "/" + session.get("id").asString();
    }

    private static String messages(Team team, JsonNode incident, JsonNode session) {
        return session(team, incident, session) + "/messages";
    }

    private static List<String> ids(JsonNode page) {
        List<String> ids = new ArrayList<>();
        page.get("content").forEach(session -> ids.add(session.get("id").asString()));
        return ids;
    }

    private static void changeStatus(Team team, JsonNode incident, String status, long version, String reason) {
        var body = JSON.createObjectNode().put("status", status).put("version", version);
        if (reason != null) {
            body.put("reason", reason);
        }
        HttpResponse<String> changed = team.onCall().patch(path(team, incident) + "/status", body.toString());
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
    }

    /**
     * The provider's messages after the system prompt and the incident block (spec 011), as
     * {@code role:content}, in the order it received them.
     */
    private static List<String> turns(JsonNode providerBody) {
        JsonNode messages = providerBody.get("messages");
        assertThat(messages.get(0).get("role").asString()).isEqualTo("system");
        assertThat(messages.get(1).get("role").asString()).isEqualTo("user");
        assertThat(messages.get(1).get("content").asString()).contains("<incident>");
        List<String> turns = new ArrayList<>();
        for (int index = 2; index < messages.size(); index++) {
            JsonNode message = messages.get(index);
            turns.add(message.get("role").asString() + ":" + message.get("content").asString());
        }
        return turns;
    }
}
