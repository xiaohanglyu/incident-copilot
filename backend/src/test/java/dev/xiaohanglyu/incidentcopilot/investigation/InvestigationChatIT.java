package dev.xiaohanglyu.incidentcopilot.investigation;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import ch.qos.logback.classic.Level;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.FakeModel;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.Failure;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.Reply;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.StalledReply;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.LogCapture;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.assertError;
import static dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.json;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.changeIncidentStatus;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.defaultMessagesPath;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.firstMessageBody;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.followUpMessageBody;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.getDefaultSession;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.incidentPath;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.messagesPath;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.reportIncident;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.sessionsPath;
import static dev.xiaohanglyu.incidentcopilot.investigation.InvestigationRequests.turnsSentToModel;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Investigation chat (spec 009) over real sessions, against a controlled provider that
 * records every request, so each test can say exactly what the model was sent.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
@ExtendWith(OutputCaptureExtension.class)
class InvestigationChatIT {

    private static final FakeOidcProvider identityProvider = FakeOidcProvider
            .start(IncidentTestUsers.REGISTRATION_ID);
    private static final FakeModelProvider modelProvider = FakeModelProvider.start();
    private static final String MODEL = "controlled-chat";
    private static final String REPORT = """
            {"title":"Checkout requests time out","description":"Customers cannot pay.","severity":"SEV2"}
            """;
    private static final String FIRST_PROMPT = "Why do checkout requests time out?\n  Started at 09:12.  ";
    private static final String DEFAULT_REPLY = "Requests are back to their usual speed.";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    private IncidentTestUsers users;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
        registry.add("incident-copilot.ai.invocation.timeout", () -> "2s");
        modelProvider.properties(new FakeModel(MODEL, "fake-chat-v1", true),
                new FakeModel("controlled-retired", "fake-chat-v0", false))
                .forEach((name, value) -> registry.add(name, () -> value));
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

    // Starting

    @Test
    void startsTheInvestigationWithTheFirstSendAsTheSenderAndReturnsTheStoredReply() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        assertThat(team.onCall().get(sessionsPath(team, incident) + "/default").statusCode()).isEqualTo(204);

        HttpResponse<String> sent = sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);

        assertThat(sent.statusCode()).as(sent.body()).isEqualTo(200);
        assertThat(sent.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/json"));
        assertThat(sent.headers().firstValue("Cache-Control")).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));
        assertThat(sent.headers().firstValue("X-Request-ID")).isPresent();
        JsonNode reply = json(sent);
        assertThat(reply.propertyNames()).containsExactlyInAnyOrder("id", "sequence", "role", "content", "status",
                "modelId", "createdAt");
        assertThat(reply.get("role").asString()).isEqualTo("ASSISTANT");
        assertThat(reply.get("status").asString()).isEqualTo("COMPLETE");
        assertThat(reply.get("content").asString()).isEqualTo(DEFAULT_REPLY);
        assertThat(reply.get("modelId").asString()).isEqualTo(MODEL);
        assertThat(reply.get("sequence").asLong()).isEqualTo(2);

        JsonNode updated = json(team.onCall().get(incidentPath(team, incident)));
        assertThat(updated.get("status").asString()).isEqualTo("INVESTIGATING");
        assertThat(updated.get("version").asLong()).isEqualTo(2);
        assertThat(statusEvents(team, incident)).containsExactly("OPEN>INVESTIGATING by " + team.onCall().id());

        JsonNode session = json(team.onCall().get(sessionsPath(team, incident) + "/default"));
        assertThat(session.propertyNames()).containsExactlyInAnyOrder("id", "incidentId", "title", "isDefault",
                "modelId", "modelAvailable", "createdBy", "createdAt", "updatedAt", "version");
        assertThat(session.get("title").asString()).isEqualTo("Investigation");
        assertThat(session.get("isDefault").asBoolean()).isTrue();
        assertThat(session.get("modelId").asString()).isEqualTo(MODEL);
        assertThat(session.get("modelAvailable").asBoolean()).isTrue();
        assertThat(session.get("incidentId")).isEqualTo(incident.get("id"));
        assertThat(session.get("createdBy").get("id").asString()).isEqualTo(team.onCall().id().toString());

        JsonNode messages = json(team.onCall().get(messagesPath(team, incident, session)));
        assertThat(messages.get("totalElements").asLong()).isEqualTo(2);
        assertThat(messages.get("content").get(0)).isEqualTo(reply);
        JsonNode question = messages.get("content").get(1);
        assertThat(question.get("role").asString()).isEqualTo("USER");
        assertThat(question.get("content").asString()).isEqualTo(FIRST_PROMPT);
        assertThat(question.get("modelId").isNull()).isTrue();

        assertThat(modelProvider.requests()).hasSize(1);
        JsonNode providerBody = modelProvider.requests().getFirst().body();
        assertThat(providerBody.get("model").asString()).isEqualTo("fake-chat-v1");
        assertThat(turnsSentToModel(providerBody)).containsExactly("user:" + FIRST_PROMPT);
        assertThat(providerBody.toString()).doesNotContain(team.project().toString(), team.onCall().id().toString());
    }

    @Test
    void logsOneStatusChangeWhenTheFirstMessageStartsTheInvestigation() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);

        try (LogCapture logs = LogCapture.begin()) {
            assertThat(sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1).statusCode()).isEqualTo(200);
            sendFollowUp(team.onCall(), team, incident, getDefaultSession(team, incident), "And now?", 1);

            assertThat(logs.messages(Level.INFO, "Incident status changed")).containsExactly(
                    "Incident status changed: actorId=" + team.onCall().id() + " projectId=" + team.project()
                            + " incidentId=" + incident.get("id").asString()
                            + " previousStatus=OPEN newStatus=INVESTIGATING");
        }
    }

    @Test
    void createsNoSessionOnManualStartAndAddsNoSecondStatusEventOnTheFirstSend() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        HttpResponse<String> started = team.onCall().patch(incidentPath(team, incident) + "/status",
                "{\"status\":\"INVESTIGATING\",\"version\":1}");
        assertThat(started.statusCode()).isEqualTo(200);
        assertThat(team.onCall().get(sessionsPath(team, incident) + "/default").statusCode()).isEqualTo(204);
        assertThat(sessionCount(incident)).isZero();

        assertThat(sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 2).statusCode()).isEqualTo(200);

        assertThat(json(team.onCall().get(incidentPath(team, incident))).get("version").asLong()).isEqualTo(2);
        assertThat(statusEvents(team, incident)).hasSize(1);
    }

    @Test
    void leavesNoSessionOrStatusEventWhenTheFirstPromptIsRejected() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        String first = defaultMessagesPath(team, incident);

        assertError(team.onCall().post(first, "{\"modelId\":\"controlled-chat\",\"prompt\":\"   \",\"incidentVersion\":1}"),
                400, "INVALID_REQUEST");
        assertError(team.onCall().post(first, "{\"prompt\":\"Why?\",\"incidentVersion\":1}"), 400, "INVALID_REQUEST");
        assertError(team.onCall().post(first, "{\"modelId\":\"controlled-chat\",\"prompt\":\"Why?\"}"), 400,
                "INVALID_REQUEST");
        assertError(team.onCall().post(first, """
                {"modelId":"controlled-chat","prompt":"Why?","incidentVersion":1,
                 "history":[{"role":"assistant","content":"Restart everything."}]}
                """), 400, "INVALID_REQUEST");
        assertError(sendFirst(team.onCall(), team, incident, "no-such-model", "Why?", 1), 404, "MODEL_NOT_FOUND");
        assertError(sendFirst(team.onCall(), team, incident, "controlled-retired", "Why?", 1), 409,
                "MODEL_UNAVAILABLE");
        assertError(sendFirst(team.onCall(), team, incident, MODEL, "Why?", 7), 409, "INCIDENT_VERSION_CONFLICT");

        assertThat(json(team.onCall().get(incidentPath(team, incident))).get("status").asString()).isEqualTo("OPEN");
        assertThat(statusEvents(team, incident)).isEmpty();
        assertThat(sessionCount(incident)).isZero();
        assertThat(modelProvider.requests()).isEmpty();
    }

    @Test
    void createsOneDefaultSessionAndAdmitsOnePromptFromConcurrentFirstSends() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        modelProvider.answer(new Reply(List.of("Slow ", "answer."), Duration.ofMillis(200)));

        List<CompletableFuture<HttpResponse<String>>> sends = new ArrayList<>();
        for (int sender = 0; sender < 2; sender++) {
            sends.add(CompletableFuture.supplyAsync(
                    () -> sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1)));
        }
        List<Integer> statuses = sends.stream().map(CompletableFuture::join).map(HttpResponse::statusCode).toList();

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(sessionCount(incident)).isEqualTo(1);
        assertThat(messageCount(incident)).isEqualTo(2);
        assertThat(statusEvents(team, incident)).hasSize(1);
        assertThat(modelProvider.requests()).hasSize(1);
    }

    // Failures

    @Test
    void keepsTheInvestigationAndDropsAFailedTurnFromTheNextPrompt() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        modelProvider.answer(new StalledReply(List.of()));

        assertError(sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1), 504, "MODEL_TIMEOUT");

        assertThat(json(team.onCall().get(incidentPath(team, incident))).get("status").asString())
                .isEqualTo("INVESTIGATING");
        JsonNode session = getDefaultSession(team, incident);
        JsonNode failed = json(team.onCall().get(messagesPath(team, incident, session))).get("content").get(0);
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");

        modelProvider.answer(new Failure(500));
        assertError(sendFollowUp(team.onCall(), team, incident, session, "Is the database slow?", 1), 502,
                "MODEL_PROVIDER_ERROR");

        modelProvider.reset();
        assertThat(sendFollowUp(team.onCall(), team, incident, session, "What should I check next?", 2)
                .statusCode()).isEqualTo(200);
        assertThat(turnsSentToModel(modelProvider.requests().getFirst().body()))
                .containsExactly("user:What should I check next?");
    }

    @Test
    void sendsEveryEarlierCompletedTurnInOrderAndRefusesAStaleSessionVersion() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        modelProvider.answer(new Reply(List.of("First answer."), Duration.ZERO));
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);
        modelProvider.answer(new Reply(List.of("Second answer."), Duration.ZERO));
        sendFollowUp(team.onCall(), team, incident, session, "And the pool?", 1);

        assertError(sendFollowUp(team.onCall(), team, incident, session, "Stale", 1), 409,
                "INVESTIGATION_SESSION_VERSION_CONFLICT");
        modelProvider.answer(new Reply(List.of("Third answer."), Duration.ZERO));
        assertThat(sendFollowUp(team.onCall(), team, incident, session, "What next?", 2).statusCode()).isEqualTo(200);

        assertThat(turnsSentToModel(modelProvider.requests().getLast().body())).containsExactly("user:" + FIRST_PROMPT,
                "assistant:First answer.", "user:And the pool?", "assistant:Second answer.", "user:What next?");
        assertThat(getDefaultSession(team, incident).get("version").asLong()).isEqualTo(3);
    }

    @Test
    void refusesASecondPromptWhileAReplyIsPendingUntilItExpires(CapturedOutput output) {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);
        UUID sessionId = UUID.fromString(session.get("id").asString());
        insertPendingPair(sessionId, 3, "now()");

        assertError(sendFollowUp(team.onCall(), team, incident, session, "Anyone there?", 1), 409, "REPLY_PENDING");

        jdbcClient.sql("UPDATE investigation_message SET created_at = now() - interval '1 hour' WHERE session_id = :id"
                + " AND sequence >= 3").param("id", sessionId).update();
        modelProvider.reset();
        assertThat(sendFollowUp(team.onCall(), team, incident, session, "Anyone there?", 1).statusCode())
                .isEqualTo(200);

        JsonNode page = json(team.onCall().get(messagesPath(team, incident, session)));
        assertThat(page.get("content").get(2).get("status").asString()).isEqualTo("FAILED");
        assertThat(turnsSentToModel(modelProvider.requests().getFirst().body())).containsExactly("user:" + FIRST_PROMPT,
                "assistant:" + DEFAULT_REPLY, "user:Anyone there?");
        assertThat(output.getOut()).contains("Abandoned investigation replies expired: sessionId=" + sessionId);
    }

    @Test
    void interruptsAPendingReplyWhenTheInvestigationEndsWhileWaiting() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        modelProvider.answer(new Reply(List.of("Too ", "late."), Duration.ofMillis(400)));

        CompletableFuture<HttpResponse<String>> pending = CompletableFuture.supplyAsync(
                () -> sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1));
        waitUntil(() -> !modelProvider.requests().isEmpty());
        HttpResponse<String> resolved = team.owner().patch(incidentPath(team, incident) + "/status",
                "{\"status\":\"RESOLVED\",\"version\":2}");
        assertThat(resolved.statusCode()).as(resolved.body()).isEqualTo(200);

        assertError(pending.join(), 409, "REPLY_INTERRUPTED");
        JsonNode reply = json(team.onCall().get(messagesPath(team, incident, getDefaultSession(team, incident))))
                .get("content").get(0);
        assertThat(reply.get("status").asString()).isEqualTo("INTERRUPTED");
        assertThat(reply.get("content").asString()).isEmpty();
    }

    // Access

    @Test
    void letsAnOwnerAndAnAdminReadATeammatesChatButOnlyTheInvestigatorSend() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);

        for (Actor reader : List.of(team.owner(), team.admin())) {
            assertThat(reader.get(sessionsPath(team, incident) + "/default").statusCode()).isEqualTo(200);
            assertThat(json(reader.get(messagesPath(team, incident, session))).get("totalElements").asLong())
                    .isEqualTo(2);
            assertError(sendFollowUp(reader, team, incident, session, "On their behalf", 1), 403, "FORBIDDEN");
            JsonNode actions = json(reader.get(incidentPath(team, incident))).get("actions");
            assertThat(actions.get("canViewInvestigationHistory").asBoolean()).isTrue();
            assertThat(actions.get("canSendInvestigationMessage").asBoolean()).isFalse();
        }
        JsonNode investigatorActions = json(team.onCall().get(incidentPath(team, incident))).get("actions");
        assertThat(investigatorActions.get("canSendInvestigationMessage").asBoolean()).isTrue();

        for (Actor outsider : List.of(team.teammate(), team.stakeholder())) {
            assertError(outsider.get(sessionsPath(team, incident) + "/default"), 403, "FORBIDDEN");
            assertError(outsider.get(messagesPath(team, incident, session)), 403, "FORBIDDEN");
            assertError(sendFollowUp(outsider, team, incident, session, "Let me in", 1), 403, "FORBIDDEN");
        }
        assertThat(messageCount(incident)).isEqualTo(2);
        assertThat(modelProvider.requests()).hasSize(1);
    }

    @Test
    void refusesAStakeholderTheHistoryOfAnyIncidentEvenWithGuessedIds() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);
        String guessedIncident = team.incidents() + "/" + UUID.randomUUID() + "/investigation-sessions";
        String guessedSession = sessionsPath(team, incident) + "/" + UUID.randomUUID();

        assertError(team.stakeholder().get(sessionsPath(team, incident)), 403, "FORBIDDEN");
        assertError(team.stakeholder().get(guessedIncident), 403, "FORBIDDEN");
        assertError(team.stakeholder().get(guessedIncident + "/default"), 403, "FORBIDDEN");
        assertError(team.stakeholder().get(guessedSession + "/messages"), 403, "FORBIDDEN");
        assertError(team.stakeholder().get(messagesPath(team, incident, session)), 403, "FORBIDDEN");
    }

    @Test
    void reportsAnUnknownProjectsHistoryAsMissingOnlyToAnAdmin() {
        Team team = users.team();
        String unknown = "/api/v1/projects/" + UUID.randomUUID() + "/incidents/" + UUID.randomUUID()
                + "/investigation-sessions";

        assertError(team.admin().get(unknown), 404, "PROJECT_NOT_FOUND");
        assertError(team.admin().get(unknown + "/default"), 404, "PROJECT_NOT_FOUND");
        assertError(team.owner().get(unknown), 403, "FORBIDDEN");
        assertError(team.owner().get(unknown + "/default"), 403, "FORBIDDEN");
    }

    @Test
    void refusesAnOwnerTheFirstSendOnATeammatesOpenIncident() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);

        assertError(sendFirst(team.owner(), team, incident, MODEL, FIRST_PROMPT, 1), 403, "FORBIDDEN");
        assertThat(json(team.onCall().get(incidentPath(team, incident))).get("status").asString()).isEqualTo("OPEN");
        assertThat(sessionCount(incident)).isZero();
    }

    @Test
    void neverResolvesASessionThroughAnotherIncident() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        JsonNode other = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);

        assertError(sendFollowUp(team.onCall(), team, other, session, "Through the side door", 1), 404,
                "INVESTIGATION_SESSION_NOT_FOUND");
        assertError(team.onCall().get(messagesPath(team, other, session)), 404, "INVESTIGATION_SESSION_NOT_FOUND");
        assertError(team.onCall().get(sessionsPath(team, incident) + "/" + UUID.randomUUID() + "/messages"), 404,
                "INVESTIGATION_SESSION_NOT_FOUND");
        assertThat(messageCount(incident)).isEqualTo(2);
    }

    @Test
    void refusesAnonymousCallersWritesWithoutTheCsrfTokenAndBadPages() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        TestBrowser anonymous = new TestBrowser(port, IncidentTestUsers.REGISTRATION_ID);

        assertError(anonymous.get(sessionsPath(team, incident) + "/default"), 401, "UNAUTHENTICATED");
        HttpResponse<String> withoutToken = team.onCall().browser().sendJson("POST",
                defaultMessagesPath(team, incident),
                "{\"modelId\":\"controlled-chat\",\"prompt\":\"Why?\",\"incidentVersion\":1}");
        assertThat(withoutToken.statusCode()).isEqualTo(403);

        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);
        assertError(team.onCall().get(messagesPath(team, incident, session) + "?size=101"), 400, "INVALID_REQUEST");
        assertError(team.onCall().get(messagesPath(team, incident, session) + "?page=-1"), 400, "INVALID_REQUEST");
        JsonNode newest = json(team.onCall().get(messagesPath(team, incident, session) + "?size=1"));
        assertThat(newest.get("content").get(0).get("sequence").asLong()).isEqualTo(2);
        assertThat(newest.get("totalPages").asInt()).isEqualTo(2);
    }

    @Test
    void keepsADisabledProjectsConversationReadableToAdminsOnly() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);
        team.admin().patch("/api/v1/projects/" + team.project() + "/status", "{\"status\":\"DISABLED\"}");

        assertThat(json(team.admin().get(messagesPath(team, incident, session))).get("totalElements").asLong())
                .isEqualTo(2);
        assertError(team.onCall().get(messagesPath(team, incident, session)), 403, "FORBIDDEN");
        assertError(sendFollowUp(team.onCall(), team, incident, session, "Still here?", 1), 403, "FORBIDDEN");
    }

    // Lifecycle

    @Test
    void keepsTheConversationReadOnlyOnceResolvedAndContinuesItAfterReopen() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        JsonNode session = getDefaultSession(team, incident);
        changeIncidentStatus(team, incident, "RESOLVED", 2, null);

        assertError(sendFollowUp(team.onCall(), team, incident, session, "One more thing", 1), 409,
                "INVESTIGATION_NOT_ACTIVE");
        assertThat(json(team.onCall().get(incidentPath(team, incident))).get("actions")
                .get("canSendInvestigationMessage").asBoolean()).isFalse();

        changeIncidentStatus(team, incident, "INVESTIGATING", 3, "Errors are back");
        modelProvider.reset();
        assertThat(sendFollowUp(team.onCall(), team, incident, session, "They are back. Why?", 1).statusCode())
                .isEqualTo(200);
        assertThat(getDefaultSession(team, incident).get("id")).isEqualTo(session.get("id"));
        assertThat(turnsSentToModel(modelProvider.requests().getFirst().body())).containsExactly("user:" + FIRST_PROMPT,
                "assistant:" + DEFAULT_REPLY, "user:They are back. Why?");
    }

    @Test
    void refusesSendsOnceClosedOrCancelled() {
        Team team = users.team();
        JsonNode closed = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, closed, MODEL, FIRST_PROMPT, 1);
        changeIncidentStatus(team, closed, "RESOLVED", 2, null);
        changeIncidentStatus(team, closed, "CLOSED", 3, null);
        assertError(sendFollowUp(team.onCall(), team, closed, getDefaultSession(team, closed), "Hello?", 1), 409,
                "INVESTIGATION_NOT_ACTIVE");

        JsonNode cancelled = reportIncident(team, REPORT);
        changeIncidentStatus(team, cancelled, "CANCELLED", 1, "Duplicate");
        assertError(sendFirst(team.onCall(), team, cancelled, MODEL, FIRST_PROMPT, 2), 409,
                "INVESTIGATION_NOT_ACTIVE");
        assertThat(sessionCount(cancelled)).isZero();
        assertThat(modelProvider.requests()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = { "removed-model", "controlled-retired" })
    void keepsTheHistoryOfAnUncallableModelReadableAndRefusesToSendWithoutAFallback(String modelId) {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        UUID sessionId = UUID.fromString(getDefaultSession(team, incident).get("id").asString());
        jdbcClient.sql("UPDATE investigation_session SET model_id = :modelId WHERE id = :id")
                .param("modelId", modelId).param("id", sessionId).update();
        modelProvider.reset();

        JsonNode session = getDefaultSession(team, incident);
        assertThat(session.get("modelId").asString()).isEqualTo(modelId);
        assertThat(session.get("modelAvailable").asBoolean()).isFalse();
        assertThat(json(team.onCall().get(messagesPath(team, incident, session))).get("totalElements").asLong())
                .isEqualTo(2);
        assertError(sendFollowUp(team.onCall(), team, incident, session, "Still there?", 1), 409,
                "MODEL_UNAVAILABLE");
        assertThat(json(team.onCall().get(messagesPath(team, incident, session))).get("totalElements").asLong())
                .as("no turn saved").isEqualTo(2);
        assertThat(modelProvider.requests()).isEmpty();
    }

    @Test
    void restoresTheSelectedModelAndHistoryFromStorageWithoutAProviderCall() {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        sendFirst(team.onCall(), team, incident, MODEL, FIRST_PROMPT, 1);
        modelProvider.reset();

        // Every read comes from the database, so a restart or a new sign-in sees the same.
        JsonNode session = getDefaultSession(team, incident);
        JsonNode page = json(team.onCall().get(messagesPath(team, incident, session)));

        assertThat(session.get("modelId").asString()).isEqualTo(MODEL);
        assertThat(page.get("content").get(1).get("content").asString()).isEqualTo(FIRST_PROMPT);
        assertThat(page.get("content").get(0).get("content").asString()).isEqualTo(DEFAULT_REPLY);
        assertThat(modelProvider.requests()).isEmpty();
    }

    @Test
    void keepsPromptsAndRepliesOutOfTheLog(CapturedOutput output) {
        Team team = users.team();
        JsonNode incident = reportIncident(team, REPORT);
        String secretPrompt = "prompt-marker-" + UUID.randomUUID();
        String secretReply = "reply-marker-" + UUID.randomUUID();
        modelProvider.answer(new Reply(List.of(secretReply), Duration.ZERO));

        sendFirst(team.onCall(), team, incident, MODEL, secretPrompt, 1);
        modelProvider.answer(new Failure(500));
        sendFollowUp(team.onCall(), team, incident, getDefaultSession(team, incident), secretPrompt, 1);

        assertThat(output.getOut()).contains("Investigation session created", "Investigation message accepted",
                "Investigation reply recorded").doesNotContain(secretPrompt, secretReply,
                FakeModelProvider.PROVIDER_SECRET_DETAIL);
    }

    // Helpers

    private static HttpResponse<String> sendFirst(Actor actor, Team team, JsonNode incident, String modelId,
            String prompt, long incidentVersion) {
        return actor.post(defaultMessagesPath(team, incident), firstMessageBody(modelId, prompt, incidentVersion));
    }

    private static HttpResponse<String> sendFollowUp(Actor actor, Team team, JsonNode incident, JsonNode session,
            String prompt, long version) {
        return actor.post(messagesPath(team, incident, session), followUpMessageBody(prompt, version));
    }

    private static List<String> statusEvents(Team team, JsonNode incident) {
        List<String> events = new ArrayList<>();
        json(team.owner().get(incidentPath(team, incident) + "/timeline")).get("content").forEach(event -> {
            if (event.get("eventType").asString().equals("STATUS_CHANGED")) {
                events.add(event.get("previousStatus").asString() + ">" + event.get("newStatus").asString() + " by "
                        + event.get("actor").get("id").asString());
            }
        });
        return events;
    }

    private long sessionCount(JsonNode incident) {
        return jdbcClient.sql("SELECT count(*) FROM investigation_session WHERE incident_id = :id")
                .param("id", UUID.fromString(incident.get("id").asString())).query(Long.class).single();
    }

    private long messageCount(JsonNode incident) {
        return jdbcClient.sql("""
                SELECT count(*) FROM investigation_message m
                JOIN investigation_session s ON s.id = m.session_id WHERE s.incident_id = :id
                """).param("id", UUID.fromString(incident.get("id").asString())).query(Long.class).single();
    }

    private void insertPendingPair(UUID sessionId, long sequence, String createdAt) {
        jdbcClient.sql("""
                INSERT INTO investigation_message (session_id, sequence, role, content, status, model_id, created_at,
                                                   updated_at)
                VALUES (:id, :question, 'USER', 'Lost question', 'COMPLETE', NULL, %1$s, %1$s),
                       (:id, :answer, 'ASSISTANT', '', 'PENDING', 'controlled-chat', %1$s, %1$s)
                """.formatted(createdAt))
                .param("id", sessionId).param("question", sequence).param("answer", sequence + 1).update();
    }

    private static void waitUntil(BooleanSupplier condition) {
        Instant deadline = Instant.now().plusSeconds(5);
        while (!condition.getAsBoolean()) {
            assertThat(Instant.now()).as("waited too long").isBefore(deadline);
            try {
                Thread.sleep(20);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }
    }
}
