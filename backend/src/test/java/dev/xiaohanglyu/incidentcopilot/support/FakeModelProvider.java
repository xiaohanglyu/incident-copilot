package dev.xiaohanglyu.incidentcopilot.support;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An OpenAI-compatible chat endpoint whose answers a test chooses, listening only on the
 * loopback address. It records every request and notices when a caller hangs up while it
 * is still answering.
 *
 * <p>An investigation's system prompt asks for an outcome line before a final answer. For a
 * request with a system prompt, text without one gets {@code OUTCOME: COMPLETED} in front,
 * so a test that is not about outcomes need not mention them.
 *
 * <p>Streamed answers are written a few bytes at a time, so multi-byte characters and
 * event frames arrive split across network reads.
 */
public final class FakeModelProvider implements AutoCloseable {

    /**
     * What the provider says in a body it was told to fail with; must never reach a client or a log.
     */
    public static final String PROVIDER_SECRET_DETAIL = "provider-internal-detail-4d1f";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int WRITE_SLICE_BYTES = 3;
    private static final Duration KEEP_ALIVE = Duration.ofMillis(50);
    private static final Duration RELEASE_TIMEOUT = Duration.ofSeconds(10);

    /**
     * How to answer. Applies to every request until the next {@link #answer} or {@link #reset()}.
     */
    public sealed interface Answer {
    }

    /**
     * The reply, whole or streamed in these pieces, each after {@code pause}; a whole reply waits for all of them.
     */
    public record Reply(List<String> pieces, Duration pause) implements Answer {

        public String text() {
            return String.join("", pieces);
        }
    }

    /**
     * An HTTP error with a body that quotes internal detail.
     */
    public record Failure(int status) implements Answer {
    }

    /**
     * Streams these pieces, then an event that is not a chunk.
     */
    public record GarbledReply(List<String> pieces) implements Answer {
    }

    /**
     * Streams these pieces, then keeps the connection open without another word.
     */
    public record StalledReply(List<String> pieces) implements Answer {
    }

    /**
     * A 200 whose body is not a chat completion.
     */
    public record Garbage() implements Answer {
    }

    /**
     * Streams these pieces, waits until {@code release} opens, then streams the rest. Lets a
     * test change something while the reply is surely still running. If {@code release} stays
     * shut, as when the test fails first, the connection closes without the rest.
     */
    public record HeldReply(List<String> pieces, CountDownLatch release, List<String> rest) implements Answer {
    }

    /**
     * One tool call the model asks for, with its arguments as the JSON text a model writes.
     */
    public record ToolRequest(String id, String name, String arguments) {
    }

    /**
     * Asks for these tool calls, streamed with each call's arguments split in two.
     */
    public record ToolRequests(List<ToolRequest> requests) implements Answer {
    }

    /**
     * Chooses the answer from what the model was sent, as a model that reads tool results does.
     */
    public record ScriptedAnswer(Function<Request, Answer> decision) implements Answer {
    }

    /**
     * A model to configure, with its application ID and the name the provider knows it by.
     */
    public record FakeModel(String id, String name, boolean enabled) {
    }

    public record Request(String path, String authorization, JsonNode body) {

        public boolean isStreaming() {
            return body.path("stream").asBoolean(false);
        }
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger hangUps = new AtomicInteger();
    private volatile Answer answer;

    private FakeModelProvider(HttpServer server) {
        this.server = server;
        reset();
    }

    public static FakeModelProvider start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            FakeModelProvider provider = new FakeModelProvider(server);
            server.createContext("/v1/chat/completions", provider::handle);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            return provider;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    /**
     * The settings that make this the application's only provider, serving these models.
     */
    public Map<String, String> properties(FakeModel... models) {
        String provider = "incident-copilot.ai.providers[0]";
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put(provider + ".id", "controlled");
        properties.put(provider + ".name", "Controlled");
        properties.put(provider + ".type", "OPENAI_COMPATIBLE");
        properties.put(provider + ".base-url", baseUrl());
        for (int index = 0; index < models.length; index++) {
            FakeModel model = models[index];
            String prefix = provider + ".models[" + index + "]";
            properties.put(prefix + ".id", model.id());
            properties.put(prefix + ".name", model.name());
            properties.put(prefix + ".display-name", "Controlled " + model.name());
            properties.put(prefix + ".context-window", "8192");
            properties.put(prefix + ".max-output-tokens", "512");
            properties.put(prefix + ".tokenizer", "fake-tokenizer");
            properties.put(prefix + ".enabled", String.valueOf(model.enabled()));
        }
        return properties;
    }

    public void answer(Answer answer) {
        this.answer = answer;
    }

    /**
     * Back to a short reply in two pieces, with no requests or hang-ups recorded.
     */
    public void reset() {
        answer = new Reply(List.of("Requests are back", " to their usual speed."), Duration.ZERO);
        requests.clear();
        hangUps.set(0);
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    /**
     * Answers the provider was still writing when the caller closed the connection.
     */
    public int hangUps() {
        return hangUps.get();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            JsonNode body = JSON.readTree(exchange.getRequestBody().readAllBytes());
            Request request = new Request(exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("Authorization"), body);
            requests.add(request);

            try {
                respond(exchange, request, answer);
            } catch (IOException hungUp) {
                hangUps.incrementAndGet();
            }
        }
    }

    private void respond(HttpExchange exchange, Request request, Answer current) throws IOException {
        switch (current) {
            case ScriptedAnswer decide -> respond(exchange, request, decide.decision().apply(request));
            case ToolRequests toolRequests -> {
                OutputStream out = startStream(exchange);
                for (int index = 0; index < toolRequests.requests().size(); index++) {
                    ToolRequest requested = toolRequests.requests().get(index);
                    int middle = requested.arguments().length() / 2;
                    writeSliced(out, event(chunk(toolCallDelta(index, Map.of("id", requested.id(), "type", "function",
                            "function", Map.of("name", requested.name(),
                                    "arguments", requested.arguments().substring(0, middle)))), null)));
                    writeSliced(out, event(chunk(toolCallDelta(index, Map.of(
                            "function", Map.of("arguments", requested.arguments().substring(middle)))), null)));
                }
                writeSliced(out, event(chunk(Map.of(), "tool_calls")));
                writeSliced(out, "data: [DONE]\n\n");
            }
            case Failure failure -> sendJson(exchange, failure.status(),
                    Map.of("error", Map.of("message", "Upstream failed: " + PROVIDER_SECRET_DETAIL, "type", "server_error")));
            case Garbage ignored -> sendJson(exchange, 200, Map.of("unexpected", PROVIDER_SECRET_DETAIL));
            case Reply reply when !request.isStreaming() -> {
                for (int piece = 0; piece < reply.pieces().size(); piece++) {
                    pause(reply.pause());
                }
                sendJson(exchange, 200, completion(reply.text()));
            }
            case Reply reply -> {
                OutputStream out = startStream(exchange);
                for (String piece : answerPieces(request, reply.pieces())) {
                    pause(reply.pause());
                    writeSliced(out, event(chunk(Map.of("content", piece), null)));
                }
                writeSliced(out, event(chunk(Map.of(), "stop")));
                writeSliced(out, "data: [DONE]\n\n");
            }
            case GarbledReply garble -> {
                OutputStream out = startStream(exchange);
                for (String piece : answerPieces(request, garble.pieces())) {
                    writeSliced(out, event(chunk(Map.of("content", piece), null)));
                }
                writeSliced(out, "data: {" + PROVIDER_SECRET_DETAIL + "\n\n");
            }
            case HeldReply hold -> {
                OutputStream out = startStream(exchange);
                for (String piece : answerPieces(request, hold.pieces())) {
                    writeSliced(out, event(chunk(Map.of("content", piece), null)));
                }
                awaitRelease(hold.release());
                for (String piece : hold.rest()) {
                    writeSliced(out, event(chunk(Map.of("content", piece), null)));
                }
                writeSliced(out, event(chunk(Map.of(), "stop")));
                writeSliced(out, "data: [DONE]\n\n");
            }
            case StalledReply stall when !request.isStreaming() -> {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 0);
                keepAlive(exchange.getResponseBody(), " ");
            }
            case StalledReply stall -> {
                OutputStream out = startStream(exchange);
                for (String piece : answerPieces(request, stall.pieces())) {
                    writeSliced(out, event(chunk(Map.of("content", piece), null)));
                }
                keepAlive(out, ": still thinking\n\n");
            }
        }
    }

    private static List<String> answerPieces(Request request, List<String> pieces) {
        boolean isInvestigation = request.body().at("/messages/0/role").asString("").equals("system");

        if (!isInvestigation || pieces.isEmpty() || pieces.getFirst().startsWith("OUTCOME:")) {
            return pieces;
        }
        List<String> withOutcome = new ArrayList<>(pieces);
        withOutcome.set(0, "OUTCOME: COMPLETED\n" + pieces.getFirst());
        return withOutcome;
    }

    private static Map<String, Object> toolCallDelta(int index, Map<String, Object> fields) {
        Map<String, Object> toolCall = new LinkedHashMap<>(fields);
        toolCall.put("index", index);
        return Map.of("tool_calls", List.of(toolCall));
    }

    // Writes something harmless until the caller hangs up, which throws.
    private static void keepAlive(OutputStream out, String filler) throws IOException {
        while (true) {
            pause(KEEP_ALIVE);
            out.write(filler.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private static OutputStream startStream(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.sendResponseHeaders(200, 0);
        return exchange.getResponseBody();
    }

    private static void writeSliced(OutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        for (int from = 0; from < bytes.length; from += WRITE_SLICE_BYTES) {
            out.write(bytes, from, Math.min(WRITE_SLICE_BYTES, bytes.length - from));
            out.flush();
        }
    }

    private static void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static String event(Map<String, Object> data) {
        return "data: " + JSON.writeValueAsString(data) + "\n\n";
    }

    private static Map<String, Object> completion(String text) {
        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("index", 0);
        choice.put("message", Map.of("role", "assistant", "content", text));
        choice.put("finish_reason", "stop");
        choice.put("logprobs", null);
        return Map.of("id", "chatcmpl-fake", "object", "chat.completion", "created", 1, "model", "fake",
                "choices", List.of(choice),
                "usage", Map.of("prompt_tokens", 1, "completion_tokens", 1, "total_tokens", 2));
    }

    private static Map<String, Object> chunk(Map<String, Object> delta, String finishReason) {
        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("index", 0);
        choice.put("delta", delta);
        choice.put("finish_reason", finishReason);
        choice.put("logprobs", null);
        return Map.of("id", "chatcmpl-fake", "object", "chat.completion.chunk", "created", 1, "model", "fake",
                "choices", new ArrayList<>(List.of(choice)));
    }

    private static void pause(Duration duration) {
        if (duration.isZero()) {
            return;
        }
        try {
            Thread.sleep(duration);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            if (!release.await(RELEASE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IllegalStateException("The test did not release the held reply within " + RELEASE_TIMEOUT);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while holding a reply", exception);
        }
    }
}
