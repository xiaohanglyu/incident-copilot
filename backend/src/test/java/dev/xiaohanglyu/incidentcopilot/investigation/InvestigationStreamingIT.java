package dev.xiaohanglyu.incidentcopilot.investigation;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Actor;
import dev.xiaohanglyu.incidentcopilot.incident.IncidentTestUsers.Team;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.HoldAfter;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.Reply;
import dev.xiaohanglyu.incidentcopilot.support.FakeModelProvider.StallAfter;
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
 * Investigation streaming (spec 009-001): the same Sends as 009, asked for as server-sent
 * events. A raw socket stands in for the browser where a test must read a stream while it
 * is still open, or walk away from it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
@ExtendWith(OutputCaptureExtension.class)
class InvestigationStreamingIT {

    private static final FakeOidcProvider identityProvider = FakeOidcProvider
            .start(IncidentTestUsers.REGISTRATION_ID);
    private static final FakeModelProvider modelProvider = FakeModelProvider.start();
    private static final String MODEL = "controlled-chat";
    private static final String STREAM = "text/event-stream";
    private static final String REPORT = """
            {"title":"Checkout requests time out","description":"Customers cannot pay.","severity":"SEV2"}
            """;
    private static final String FIRST_PROMPT = "Why do checkout requests time out?";

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    private IncidentTestUsers users;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        identityProvider.properties().forEach((name, value) -> registry.add(name, () -> value));
        registry.add("incident-copilot.ai.invocation.timeout", () -> "3s");

        String controlled = "incident-copilot.ai.providers[0]";
        registry.add(controlled + ".id", () -> "controlled");
        registry.add(controlled + ".name", () -> "Controlled");
        registry.add(controlled + ".type", () -> "OPENAI_COMPATIBLE");
        registry.add(controlled + ".base-url", modelProvider::baseUrl);
        registry.add(controlled + ".models[0].id", () -> MODEL);
        registry.add(controlled + ".models[0].name", () -> "fake-chat-v1");
        registry.add(controlled + ".models[0].display-name", () -> "Controlled fake-chat-v1");
        registry.add(controlled + ".models[0].context-window", () -> "8192");
        registry.add(controlled + ".models[0].max-output-tokens", () -> "512");
        registry.add(controlled + ".models[0].tokenizer", () -> "fake-tokenizer");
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

    // Choosing the response

    @Test
    void answersWithTheWholeJsonReplyUnlessAStreamIsAskedFor() {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new Reply(List.of("Whole ", "answer."), Duration.ZERO));

        HttpResponse<String> whole = team.onCall().browser().sendJson("POST", first(team, incident),
                firstBody(FIRST_PROMPT, 1), "Accept", "application/json", team.onCall().csrfHeader(),
                team.onCall().csrfToken());

        assertThat(whole.statusCode()).as(whole.body()).isEqualTo(200);
        assertThat(whole.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/json"));
        assertThat(json(whole).get("content").asString()).isEqualTo("Whole answer.");
        assertThat(modelProvider.requests().getFirst().isStreaming()).isFalse();

        JsonNode session = defaultSession(team, incident);
        modelProvider.answer(new Reply(List.of("Plain."), Duration.ZERO));
        HttpResponse<String> plain = team.onCall().post(messages(team, incident, session), followUpBody("Next?", 1));
        assertThat(plain.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/json"));
        assertThat(json(plain).get("status").asString()).isEqualTo("COMPLETE");
    }

    @Test
    void streamsAFirstSendAndStoresOneCompleteReplyWithoutDuplicatedText() {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new Reply(List.of("The pool ", "is ", "exhausted."), Duration.ofMillis(100)));

        HttpResponse<String> streamed = team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 1));

        assertThat(streamed.statusCode()).isEqualTo(200);
        assertThat(streamed.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith(STREAM));
        List<Event> events = events(streamed.body());
        assertThat(events.getLast().name()).isEqualTo("done");
        assertThat(events.stream().filter(event -> !event.name().equals("delta")).count()).isEqualTo(1);
        assertThat(deltaText(events)).isEqualTo("The pool is exhausted.");
        assertThat(modelProvider.requests().getFirst().isStreaming()).isTrue();

        JsonNode page = json(team.onCall().get(messages(team, incident, defaultSession(team, incident))));
        assertThat(page.get("content")).hasSize(2);
        JsonNode reply = page.get("content").get(0);
        assertThat(reply.get("role").asString()).isEqualTo("ASSISTANT");
        assertThat(reply.get("status").asString()).isEqualTo("COMPLETE");
        assertThat(reply.get("content").asString()).isEqualTo("The pool is exhausted.");
        assertThat(json(team.onCall().get(path(team, incident))).get("status").asString()).isEqualTo("INVESTIGATING");
    }

    @Test
    void appliesTheSameChecksBeforeAnyStreamStarts() {
        Team team = users.team();
        JsonNode incident = report(team);

        assertError(team.stakeholder().stream(first(team, incident), firstBody(FIRST_PROMPT, 1)), 403,
                "FORBIDDEN");
        assertError(team.onCall().stream(first(team, incident), firstBody("   ", 1)), 400, "INVALID_REQUEST");
        assertError(team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 7)), 409,
                "INCIDENT_VERSION_CONFLICT");
        HttpResponse<String> withoutToken = team.onCall().browser().sendJson("POST", first(team, incident),
                firstBody(FIRST_PROMPT, 1), "Accept", STREAM);
        assertThat(withoutToken.statusCode()).isEqualTo(403);
        assertThat(modelProvider.requests()).isEmpty();

        modelProvider.answer(new Reply(List.of("Answer."), Duration.ZERO));
        team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 1));
        JsonNode session = defaultSession(team, incident);
        assertError(team.owner().stream(messages(team, incident, session), followUpBody("Mine?", 1)), 403,
                "FORBIDDEN");
        assertError(team.onCall().stream(messages(team, incident, session), followUpBody("Stale", 9)), 409,
                "INVESTIGATION_SESSION_VERSION_CONFLICT");
        assertThat(modelProvider.requests()).hasSize(1);
    }

    // Arriving and stopping

    @Test
    void sendsTheFirstDeltaBeforeTheReplyFinishesAndSavesItFirst() throws IOException {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new Reply(List.of("Checking the pool. ", "Then the locks."), Duration.ofMillis(800)));

        try (RawStream stream = RawStream.open(port, team.onCall(), first(team, incident), firstBody(FIRST_PROMPT, 1))) {
            stream.readUntil("Checking the pool.");

            JsonNode reply = latestReply(team, incident);
            assertThat(reply.get("status").asString()).as("not finished yet").isEqualTo("PENDING");
            assertThat(reply.get("content").asString()).as("saved before it was sent")
                    .isEqualTo("Checking the pool. ");

            stream.readUntil("event:done");
        }

        assertThat(latestReply(team, incident).get("content").asString())
                .isEqualTo("Checking the pool. Then the locks.");
    }

    @Test
    void stopsTheFirstStreamBeforeAnyTextAndLetsTheNextSendThrough() throws IOException {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new StallAfter(List.of()));

        try (RawStream stream = RawStream.open(port, team.onCall(), first(team, incident), firstBody(FIRST_PROMPT, 1))) {
            stream.readUntil("HTTP/1.1 200");
        }

        waitUntil(() -> latestReply(team, incident).get("status").asString().equals("INTERRUPTED"));
        waitUntil(() -> modelProvider.hangUps() == 1);
        assertThat(latestReply(team, incident).get("content").asString()).isEmpty();
        assertThat(json(team.onCall().get(path(team, incident))).get("status").asString()).isEqualTo("INVESTIGATING");
        assertThat(statusEvents(team, incident)).hasSize(1);

        modelProvider.answer(new Reply(List.of("Back."), Duration.ZERO));
        HttpResponse<String> next = team.onCall().stream(messages(team, incident, defaultSession(team, incident)),
                followUpBody("Still there?", 1));
        assertThat(events(next.body()).getLast().name()).isEqualTo("done");
    }

    @Test
    void keepsTheStoppedTextAndLeavesTheWholeTurnOutOfTheNextPrompt() throws IOException {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new Reply(List.of("Answer one."), Duration.ZERO));
        team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 1));
        JsonNode session = defaultSession(team, incident);

        modelProvider.answer(new StallAfter(List.of("Half an ", "answer")));
        try (RawStream stream = RawStream.open(port, team.onCall(), messages(team, incident, session),
                followUpBody("Stop me", 1))) {
            stream.readUntil("answer");
        }
        waitUntil(() -> latestReply(team, incident).get("status").asString().equals("INTERRUPTED"));
        assertThat(latestReply(team, incident).get("content").asString()).isEqualTo("Half an answer");

        modelProvider.reset();
        team.onCall().stream(messages(team, incident, session), followUpBody("What next?", 2));
        assertThat(turns(modelProvider.requests().getFirst().body())).containsExactly("user:" + FIRST_PROMPT,
                "assistant:Answer one.", "user:What next?");
    }

    // Ending badly

    @Test
    void keepsTheTextOfATimedOutStreamAndAllowsAnotherSend() {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new StallAfter(List.of("Still ", "thinking")));

        HttpResponse<String> streamed = team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 1));

        List<Event> events = events(streamed.body());
        assertThat(events.getLast().name()).isEqualTo("error");
        assertThat(JSON.readTree(events.getLast().data()).get("code").asString()).isEqualTo("MODEL_TIMEOUT");
        assertThat(events.stream().filter(event -> event.name().equals("done"))).isEmpty();
        JsonNode reply = latestReply(team, incident);
        assertThat(reply.get("status").asString()).isEqualTo("FAILED");
        assertThat(reply.get("content").asString()).isEqualTo("Still thinking");

        modelProvider.answer(new Reply(List.of("Fresh."), Duration.ZERO));
        HttpResponse<String> next = team.onCall().stream(messages(team, incident, defaultSession(team, incident)),
                followUpBody("Try again", 1));
        assertThat(events(next.body()).getLast().name()).isEqualTo("done");
        assertThat(turns(modelProvider.requests().getLast().body())).containsExactly("user:Try again");
    }

    @Test
    void neverLetsALateDeltaOverwriteAReplyThatAlreadyEnded() {
        Team team = users.team();
        JsonNode incident = report(team);
        CountDownLatch release = new CountDownLatch(1);
        modelProvider.answer(new HoldAfter(List.of("Early. "), release, List.of("Late. ", "Later.")));

        CompletableFuture<HttpResponse<String>> pending = CompletableFuture.supplyAsync(
                () -> team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 1)));
        waitUntil(() -> sessionExists(incident) && latestReply(team, incident).get("content").asString()
                .equals("Early. "));
        // As an expiry after a restart would.
        jdbcClient.sql("UPDATE investigation_message SET status = 'FAILED' WHERE status = 'PENDING' AND session_id = "
                + "(SELECT id FROM investigation_session WHERE incident_id = :id)")
                .param("id", UUID.fromString(incident.get("id").asString())).update();
        release.countDown();

        List<Event> events = events(pending.join().body());
        assertThat(events.getLast().name()).isEqualTo("error");
        assertThat(deltaText(events)).isEqualTo("Early. ");
        JsonNode reply = latestReply(team, incident);
        assertThat(reply.get("status").asString()).isEqualTo("FAILED");
        assertThat(reply.get("content").asString()).isEqualTo("Early. ");
    }

    @Test
    void interruptsTheStreamWhenTheIncidentIsResolvedOrTheSenderLosesAccess() {
        Team team = users.team();
        JsonNode incident = report(team);
        CountDownLatch resolving = new CountDownLatch(1);
        modelProvider.answer(new HoldAfter(List.of("Part one. "), resolving, List.of("Part two.")));

        CompletableFuture<HttpResponse<String>> pending = CompletableFuture.supplyAsync(
                () -> team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 1)));
        waitUntil(() -> sessionExists(incident) && !latestReply(team, incident).get("content").asString().isEmpty());
        HttpResponse<String> resolved = team.owner().patch(path(team, incident) + "/status",
                "{\"status\":\"RESOLVED\",\"version\":2}");
        assertThat(resolved.statusCode()).as(resolved.body()).isEqualTo(200);
        resolving.countDown();

        List<Event> events = events(pending.join().body());
        assertThat(JSON.readTree(events.getLast().data()).get("code").asString()).isEqualTo("REPLY_INTERRUPTED");
        JsonNode reply = latestReply(team, incident);
        assertThat(reply.get("status").asString()).isEqualTo("INTERRUPTED");
        assertThat(reply.get("content").asString()).isEqualTo(deltaText(events));

        JsonNode other = report(team);
        CountDownLatch removing = new CountDownLatch(1);
        modelProvider.answer(new HoldAfter(List.of("Part one. "), removing, List.of("Part two.")));
        CompletableFuture<HttpResponse<String>> second = CompletableFuture.supplyAsync(
                () -> team.onCall().stream(first(team, other), firstBody(FIRST_PROMPT, 1)));
        waitUntil(() -> sessionExists(other) && !latestReply(team, other).get("content").asString().isEmpty());
        jdbcClient.sql("DELETE FROM project_user_role WHERE user_id = :user AND project_id = :project")
                .param("user", team.onCall().id()).param("project", team.project()).update();
        removing.countDown();

        List<Event> lost = events(second.join().body());
        assertThat(JSON.readTree(lost.getLast().data()).get("code").asString()).isEqualTo("REPLY_INTERRUPTED");
        assertThat(replyStatus(other)).isEqualTo("INTERRUPTED");
    }

    @Test
    void keepsTheLastCheckpointWhenAnAbandonedReplyExpires() {
        Team team = users.team();
        JsonNode incident = report(team);
        modelProvider.answer(new Reply(List.of("Answer."), Duration.ZERO));
        team.onCall().stream(first(team, incident), firstBody(FIRST_PROMPT, 1));
        JsonNode session = defaultSession(team, incident);

        // What a crash leaves behind: a pending reply with its last checkpoint.
        jdbcClient.sql("""
                INSERT INTO investigation_message (session_id, sequence, role, content, status, model_id, created_at,
                                                   updated_at)
                VALUES (:id, 3, 'USER', 'Lost question', 'COMPLETE', NULL, now() - interval '1 hour',
                        now() - interval '1 hour'),
                       (:id, 4, 'ASSISTANT', 'Saved before the crash', 'PENDING', 'controlled-chat',
                        now() - interval '1 hour', now() - interval '1 hour')
                """).param("id", UUID.fromString(session.get("id").asString())).update();

        JsonNode reply = latestReply(team, incident);
        assertThat(reply.get("status").asString()).isEqualTo("FAILED");
        assertThat(reply.get("content").asString()).isEqualTo("Saved before the crash");
    }

    @Test
    void keepsStreamedTextOutOfTheLog(CapturedOutput output) {
        Team team = users.team();
        JsonNode incident = report(team);
        String prompt = "secret-prompt-" + UUID.randomUUID();
        String reply = "secret-reply-" + UUID.randomUUID();
        modelProvider.answer(new Reply(List.of(reply), Duration.ZERO));

        team.onCall().stream(first(team, incident), firstBody(prompt, 1));

        assertThat(output.getOut()).contains("Investigation reply recorded:", "status=COMPLETE mode=STREAM")
                .doesNotContain(prompt, reply);
    }

    // Helpers

    private JsonNode report(Team team) {
        HttpResponse<String> created = team.onCall().post(team.incidents(), REPORT);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        return json(created);
    }

    private static String path(Team team, JsonNode incident) {
        return team.incidents() + "/" + incident.get("id").asString();
    }

    private static String first(Team team, JsonNode incident) {
        return path(team, incident) + "/investigation-sessions/default/messages";
    }

    private static String messages(Team team, JsonNode incident, JsonNode session) {
        return path(team, incident) + "/investigation-sessions/" + session.get("id").asString() + "/messages";
    }

    private static String firstBody(String prompt, long incidentVersion) {
        return JSON.createObjectNode().put("modelId", MODEL).put("prompt", prompt)
                .put("incidentVersion", incidentVersion).toString();
    }

    private static String followUpBody(String prompt, long version) {
        return JSON.createObjectNode().put("prompt", prompt).put("version", version).toString();
    }

    private static JsonNode defaultSession(Team team, JsonNode incident) {
        HttpResponse<String> response = team.onCall().get(path(team, incident) + "/investigation-sessions/default");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return json(response);
    }

    /** The newest message, read the way an investigator reads it: newest first. */
    private static JsonNode latestReply(Team team, JsonNode incident) {
        return json(team.onCall().get(messages(team, incident, defaultSession(team, incident)))).get("content").get(0);
    }

    private boolean sessionExists(JsonNode incident) {
        return jdbcClient.sql("SELECT count(*) FROM investigation_session WHERE incident_id = :id")
                .param("id", UUID.fromString(incident.get("id").asString())).query(Long.class).single() == 1;
    }

    private String replyStatus(JsonNode incident) {
        return jdbcClient.sql("""
                SELECT m.status FROM investigation_message m JOIN investigation_session s ON s.id = m.session_id
                WHERE s.incident_id = :id AND m.role = 'ASSISTANT' ORDER BY m.sequence DESC LIMIT 1
                """).param("id", UUID.fromString(incident.get("id").asString())).query(String.class).single();
    }

    private static List<String> statusEvents(Team team, JsonNode incident) {
        List<String> events = new ArrayList<>();
        json(team.owner().get(path(team, incident) + "/timeline")).get("content").forEach(event -> {
            if (event.get("eventType").asString().equals("STATUS_CHANGED")) {
                events.add(event.get("previousStatus").asString() + ">" + event.get("newStatus").asString());
            }
        });
        return events;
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

    private record Event(String name, String data) {
    }

    private static List<Event> events(String body) {
        List<Event> events = new ArrayList<>();
        for (String frame : body.split("\n\n")) {
            String name = "message";
            StringBuilder data = new StringBuilder();
            for (String line : frame.split("\n")) {
                if (line.startsWith("event:")) {
                    name = line.substring("event:".length()).strip();
                } else if (line.startsWith("data:")) {
                    data.append(line.substring("data:".length()).stripLeading());
                }
            }
            if (!data.isEmpty() || !name.equals("message")) {
                events.add(new Event(name, data.toString()));
            }
        }
        return events;
    }

    private static String deltaText(List<Event> events) {
        StringBuilder text = new StringBuilder();
        events.stream().filter(event -> event.name().equals("delta"))
                .forEach(event -> text.append(JSON.readTree(event.data()).get("text").asString()));
        return text.toString();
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

    /** A streamed Send over a plain socket, read line by line; closing it is Stop. */
    private record RawStream(Socket socket, BufferedReader reader) implements AutoCloseable {

        static RawStream open(int port, Actor actor, String path, String jsonBody) throws IOException {
            Socket socket = new Socket("localhost", port);
            socket.setSoTimeout(5000);
            byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
            String head = "POST " + path + " HTTP/1.1\r\n"
                    + "Host: localhost:" + port + "\r\n"
                    + "Cookie: " + TestBrowser.SESSION_COOKIE + "=" + actor.browser().sessionId() + "\r\n"
                    + actor.csrfHeader() + ": " + actor.csrfToken() + "\r\n"
                    + "Accept: " + STREAM + "\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: " + payload.length + "\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(payload);
            out.flush();
            return new RawStream(socket, new BufferedReader(new InputStreamReader(socket.getInputStream(),
                    StandardCharsets.UTF_8)));
        }

        void readUntil(String text) throws IOException {
            String line;
            do {
                line = reader.readLine();
            } while (line != null && !line.contains(text));
            assertThat(line).as("a line with " + text).isNotNull();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
