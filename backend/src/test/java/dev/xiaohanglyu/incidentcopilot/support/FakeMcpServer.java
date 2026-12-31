package dev.xiaohanglyu.incidentcopilot.support;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A Streamable HTTP MCP server on the loopback address. It answers the handshake and the
 * tool list until a test queues other answers, and it records every message it receives.
 */
public final class FakeMcpServer implements AutoCloseable {

    /**
     * What the server says in every failure; must never reach a client or a log.
     */
    public static final String SERVER_SECRET_DETAIL = "mcp-server-internal-detail-7c2a";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int RELEASE_TIMEOUT_SECONDS = 10;

    /**
     * An answer that replaces the usual one for a single message.
     */
    public sealed interface Answer {
    }

    public record Status(int status, Map<String, String> headers) implements Answer {
    }

    /**
     * A 200 with a JSON-RPC error.
     */
    public record RpcError() implements Answer {
    }

    /**
     * A 200 whose body is not JSON-RPC.
     */
    public record Garbage() implements Answer {
    }

    /**
     * Closes the connection without answering.
     */
    public record HangUp() implements Answer {
    }

    /**
     * The usual answer, once {@code release} opens. {@code arrived} opens when the message is in.
     */
    public record Held(CountDownLatch arrived, CountDownLatch release) implements Answer {
    }

    public record Message(String method, String path, Headers headers) {
    }

    private final HttpServer server;
    private final Queue<Answer> queuedAnswers = new ArrayDeque<>();
    private final List<Message> messages = new CopyOnWriteArrayList<>();

    private FakeMcpServer(HttpServer server) {
        this.server = server;
    }

    public static FakeMcpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            FakeMcpServer mcpServer = new FakeMcpServer(server);
            server.createContext("/", mcpServer::handle);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            return mcpServer;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
    }

    /**
     * Answers the next messages with these, one each, before returning to the usual answers.
     */
    public void queueAnswers(Answer... answers) {
        synchronized (queuedAnswers) {
            queuedAnswers.addAll(List.of(answers));
        }
    }

    public void queueStatus(int status) {
        queueAnswers(new Status(status, Map.of()));
    }

    public void reset() {
        synchronized (queuedAnswers) {
            queuedAnswers.clear();
        }
        messages.clear();
    }

    public List<Message> messages() {
        return List.copyOf(messages);
    }

    public List<String> methods() {
        return messages.stream().map(Message::method).toList();
    }

    /**
     * How many times a client tried to open a session.
     */
    public long attemptCount() {
        return methods().stream().filter("initialize"::equals).count();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!exchange.getRequestMethod().equals("POST")) {
                exchange.sendResponseHeaders(405, -1);
                return;
            }

            JsonNode message = JSON.readTree(exchange.getRequestBody().readAllBytes());
            messages.add(new Message(message.path("method").asString(""), exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders()));

            Answer answer;
            synchronized (queuedAnswers) {
                answer = queuedAnswers.poll();
            }
            respond(exchange, message, answer);
        }
    }

    private static void respond(HttpExchange exchange, JsonNode message, Answer answer) throws IOException {
        switch (answer) {
            case null -> respondAsUsual(exchange, message);
            case Status status -> {
                status.headers().forEach(exchange.getResponseHeaders()::set);
                send(exchange, status.status(), "{\"message\": \"" + SERVER_SECRET_DETAIL + "\"}");
            }
            case RpcError ignored -> send(exchange, 200, JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id",
                    message.path("id"), "error", Map.of("code", -32603, "message", SERVER_SECRET_DETAIL))));
            case Garbage ignored -> send(exchange, 200, "{\"unexpected\": \"" + SERVER_SECRET_DETAIL + "\"}");
            case HangUp ignored -> {
                // Closing the exchange without response headers drops the connection.
            }
            case Held held -> {
                held.arrived().countDown();
                awaitRelease(held.release());
                respondAsUsual(exchange, message);
            }
        }
    }

    private static void respondAsUsual(HttpExchange exchange, JsonNode message) throws IOException {
        switch (message.path("method").asString("")) {
            case "initialize" -> sendResult(exchange, message, Map.of("protocolVersion",
                    message.at("/params/protocolVersion").asString(), "capabilities", Map.of("tools", Map.of()),
                    "serverInfo", Map.of("name", "fake", "version", "1")));
            case "tools/list" -> sendResult(exchange, message, Map.of("tools", List.of(Map.of("name", "list_commits",
                    "description", "Recent commits", "inputSchema", Map.of("type", "object")))));
            default -> exchange.sendResponseHeaders(202, -1);
        }
    }

    private static void sendResult(HttpExchange exchange, JsonNode message, Object result) throws IOException {
        send(exchange, 200,
                JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id", message.path("id"), "result", result)));
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            if (!release.await(RELEASE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The test did not release the held answer");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
