package dev.xiaohanglyu.incidentcopilot.agent.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;

import dev.xiaohanglyu.incidentcopilot.agent.config.AgentLoopProperties;
import dev.xiaohanglyu.incidentcopilot.agent.domain.AgentTurn;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelInvoker;
import dev.xiaohanglyu.incidentcopilot.tool.domain.CopilotToolDefinition;
import dev.xiaohanglyu.incidentcopilot.tool.domain.InvestigationScope;
import dev.xiaohanglyu.incidentcopilot.tool.dto.ToolExecutionView;
import dev.xiaohanglyu.incidentcopilot.tool.exception.ToolErrors;
import dev.xiaohanglyu.incidentcopilot.tool.service.ToolExecution;
import dev.xiaohanglyu.incidentcopilot.tool.service.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The loop's decisions and limits, against scripted model replies and a clock the test sets. */
class AgentLoopTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant ADMITTED_AT = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration WAIT = Duration.ofSeconds(5);

    private final ModelInvoker modelInvoker = mock(ModelInvoker.class);
    private final ToolExecution toolExecution = mock(ToolExecution.class);
    private final UUID actor = UUID.randomUUID();
    private final InvestigationScope scope = new InvestigationScope(UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID());
    private final AgentTurn turn = new AgentTurn(UUID.randomUUID(), UUID.randomUUID(), scope,
            new ModelCall(new ModelDefinition("chat", null, "chat-v1", "Chat", 8192, 512, "tokenizer", true),
                    "Why is checkout slow?", scope.projectId(), actor),
            ADMITTED_AT);

    private final Deque<Flux<AssistantMessage>> modelReplies = new ArrayDeque<>();
    private final Deque<ToolAnswer> toolAnswers = new ArrayDeque<>();
    private final List<Invocation> invocations = new ArrayList<>();
    private final List<JsonNode> executedRequests = new ArrayList<>();
    private final AtomicBoolean isEligible = new AtomicBoolean(true);
    private volatile Instant now = ADMITTED_AT;

    private record Invocation(List<Message> followUpMessages, List<ToolDefinition> tools) {
    }

    private interface ToolAnswer {
        ToolExecutionView answer() throws Exception;
    }

    @BeforeEach
    void scriptTheModelAndTheTools() {
        when(toolExecution.listAuthorizedTools(actor, scope)).thenReturn(List.of(new ToolRegistry.Registration(
                CopilotToolDefinition.builtIn("probe", "Reads one fact.", CopilotToolDefinition.GENERAL), null,
                JSON.readTree("{\"type\":\"object\"}"))));
        when(modelInvoker.streamDecision(eq(turn.modelCall()), anyList(), anyList())).thenAnswer(invocation -> {
            invocations.add(new Invocation(invocation.getArgument(1), invocation.getArgument(2)));
            return modelReplies.remove();
        });
        when(toolExecution.execute(eq(turn.requestId()), eq(actor), eq(scope), any(), any()))
                .thenAnswer(invocation -> {
                    executedRequests.add(invocation.getArgument(3));
                    return toolAnswers.remove().answer();
                });
    }

    // Deciding

    @Test
    void answersDirectlyWithOneInvocationAndNoToolCall() {
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\n", "The pool ", "is full."));

        assertThat(readAnswer()).isEqualTo("The pool is full.");

        assertThat(invocations).hasSize(1);
        assertThat(invocations.getFirst().followUpMessages()).isEmpty();
        assertThat(invocations.getFirst().tools()).extracting(ToolDefinition::name).containsExactly("probe");
        assertThat(executedRequests).isEmpty();
    }

    @Test
    void pairsEveryResultWithItsCallIdAndHidesWhatTheModelSaidOnTheWay() {
        modelReplies.add(Flux.just(new AssistantMessage("Let me look.\nFirst the pool."),
                toolRequest(call("a", "{\"key\":1}"), call("b", "{\"key\":2}"))));
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nDone."));
        toolAnswers.add(succeed("first"));
        toolAnswers.add(succeed("second"));

        assertThat(readAnswer()).isEqualTo("Done.");

        assertThat(executedRequests).extracting(request -> request.at("/arguments/key").asInt()).containsExactly(1, 2);
        List<Message> followUp = invocations.get(1).followUpMessages();
        assertThat(followUp).hasSize(3);
        assertThat(((AssistantMessage) followUp.get(0)).getToolCalls()).extracting(ToolCall::id)
                .containsExactly("a", "b");
        List<ToolResponse> responses = responsesIn(followUp);
        assertThat(responses).extracting(ToolResponse::id).containsExactly("a", "b");
        assertThat(JSON.readTree(responses.get(0).responseData()).get("data").asString()).isEqualTo("first");
        assertThat(JSON.readTree(responses.get(1).responseData()).get("data").asString()).isEqualTo("second");
        assertThat(followUp.get(2).getText()).contains("Which facts answer", "still unverified", "specific gap");
    }

    @Test
    void refusesArgumentsThatAreNotJsonThroughTheExecutorAndTreatsNoneAsEmpty() {
        modelReplies.add(Flux.just(toolRequest(call("a", "{broken"), call("b", ""))));
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nDone."));
        toolAnswers.add(fail(ToolErrors.invalid()));
        toolAnswers.add(succeed("now"));

        assertThat(readAnswer()).isEqualTo("Done.");

        assertThat(executedRequests.get(0).get("arguments").isNull()).isTrue();
        assertThat(executedRequests.get(1).get("arguments").isEmpty()).isTrue();
        assertThat(errorCodes(1)).containsExactly("INVALID_ARGUMENTS", "");
    }

    // Limits

    @Test
    void acceptsAFinalAnswerOnTheLastRound() {
        requestOneCallPerRound(9);
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nFound it."));

        assertThat(readAnswer()).isEqualTo("Found it.");
        assertThat(invocations).hasSize(10);
    }

    @Test
    void summarizesOnceWithoutToolsAfterAToolRequestOnTheLastRound() {
        requestOneCallPerRound(10);
        modelReplies.add(finalAnswer("OUTCOME: INCONCLUSIVE\nFacts so far."));

        assertThat(readAnswer())
                .isEqualTo("**Stopped early:** the limit of 10 decision rounds was reached.\n\nFacts so far.");

        assertThat(invocations).hasSize(11);
        assertThat(executedRequests).hasSize(10);
        assertThat(invocations.getLast().tools()).isEmpty();
        assertThat(invocations.getLast().followUpMessages().getLast().getText())
                .contains("the limit of 10 decision rounds was reached", "Do not claim a root cause");
    }

    @Test
    void executesOnlyTheCallTheLimitStillAllowsAndMarksTheOtherSkipped() {
        requestCalls(7);
        requestCalls(7);
        modelReplies.add(Flux.just(toolRequest(call("allowed", "{}"), call("skipped", "{}"))));
        toolAnswers.add(succeed("fifteenth"));
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nSummary."));

        assertThat(readAnswer()).startsWith("**Stopped early:** the limit of 15 tool calls was reached.");

        assertThat(executedRequests).hasSize(15);
        assertThat(invocations).hasSize(4);
        List<ToolResponse> lastBatch = responsesIn(invocations.getLast().followUpMessages());
        assertThat(lastBatch).extracting(ToolResponse::id).containsExactly("allowed", "skipped");
        JsonNode skipped = JSON.readTree(lastBatch.getLast().responseData());
        assertThat(skipped.get("status").asString()).isEqualTo("SKIPPED");
        assertThat(skipped.get("errorCode").asString()).isEqualTo("MAX_TOOL_CALLS");
    }

    @Test
    void stopsAfterThreeFailuresInARowAcrossRounds() {
        modelReplies.add(Flux.just(toolRequest(call("a", "{}"), call("b", "{}"))));
        modelReplies.add(Flux.just(toolRequest(call("c", "{}"), call("d", "{}"))));
        modelReplies.add(finalAnswer("OUTCOME: INCONCLUSIVE\nNothing worked."));
        toolAnswers.addAll(List.of(fail(ToolErrors.failed()), fail(ToolErrors.invalid()), fail(ToolErrors.timeout())));

        assertThat(readAnswer()).startsWith("**Stopped early:** the limit of 3 consecutive tool failures was reached.");

        assertThat(executedRequests).hasSize(3);
        assertThat(errorCodes(2)).containsExactly("EXECUTION_TIMEOUT", "MAX_CONSECUTIVE_FAILURES");
    }

    @Test
    void startsCountingFailuresAgainAfterASuccess() {
        modelReplies.add(Flux.just(toolRequest(call("a", "{}"), call("b", "{}"), call("c", "{}"), call("d", "{}"))));
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nRecovered."));
        toolAnswers.addAll(List.of(fail(ToolErrors.failed()), fail(ToolErrors.failed()), succeed("ok"),
                fail(ToolErrors.failed())));

        assertThat(readAnswer()).isEqualTo("Recovered.");
        assertThat(invocations.getLast().tools()).as("still allowed to call tools").isNotEmpty();
    }

    @Test
    void namesTheFirstMatchingLimitWhenSeveralCoincide() {
        AgentLoopProperties oneOfEach = new AgentLoopProperties(1, 1, 1, Duration.ofSeconds(120));
        requestCalls(1);
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nSummary."));
        assertThat(readAnswer(oneOfEach)).contains("1 tool calls");

        modelReplies.add(Flux.just(toolRequest(call("a", "{}"))));
        toolAnswers.add(fail(ToolErrors.failed()));
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nSummary."));
        assertThat(readAnswer(oneOfEach)).contains("1 consecutive tool failures");
    }

    // Failing

    @Test
    void givesTheModelASafeErrorForATimedOutToolAndGoesOn() {
        modelReplies.add(Flux.just(toolRequest(call("a", "{}"))));
        modelReplies.add(finalAnswer("OUTCOME: COMPLETED\nAnother way."));
        toolAnswers.add(fail(ToolErrors.timeout()));

        assertThat(readAnswer()).isEqualTo("Another way.");
        assertThat(errorCodes(1)).containsExactly("EXECUTION_TIMEOUT");
        assertThat(executedRequests).as("never retried").hasSize(1);
    }

    @Test
    void failsWithoutAValidOutcome() {
        modelReplies.add(finalAnswer("The pool is full."));

        assertFails("MODEL_PROVIDER_ERROR");
        assertThat(invocations).hasSize(1);
    }

    @Test
    void failsWhenTheModelRequestsAToolInAFinalAnswerOrAForcedSummary() {
        modelReplies.add(Flux.just(new AssistantMessage("OUTCOME: COMPLETED\nDone."), toolRequest(call("a", "{}"))));
        assertFails("MODEL_PROVIDER_ERROR");
        assertThat(executedRequests).isEmpty();

        requestOneCallPerRound(10);
        modelReplies.add(Flux.just(toolRequest(call("more", "{}"))));
        assertFails("MODEL_PROVIDER_ERROR");
        assertThat(executedRequests).hasSize(10);
    }

    @Test
    void failsWhenAnExecutionRecordCannotBeSaved() {
        modelReplies.add(Flux.just(toolRequest(call("a", "{}"), call("b", "{}"))));
        toolAnswers.add(fail(ToolErrors.storageUnavailable()));

        assertFails("EXECUTION_STORAGE_UNAVAILABLE");
        assertThat(executedRequests).hasSize(1);
        assertThat(invocations).hasSize(1);
    }

    @Test
    void passesOnAProviderFailureWithoutRetrying() {
        modelReplies.add(Flux.error(ModelErrors.providerError()));

        assertFails("MODEL_PROVIDER_ERROR");
        assertThat(invocations).hasSize(1);
    }

    // Stopping

    @Test
    void neverShowsTheModelAResultThatArrivesAfterAccessIsRevoked() {
        modelReplies.add(Flux.just(toolRequest(call("a", "{}"))));
        toolAnswers.add(() -> {
            isEligible.set(false);
            return view("too late");
        });

        assertFails("REPLY_INTERRUPTED");
        assertThat(invocations).hasSize(1);
    }

    @Test
    void startsNothingElseWhenStoppedDuringAToolCall() throws InterruptedException {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        modelReplies.add(Flux.just(toolRequest(call("a", "{}"), call("b", "{}"))));
        toolAnswers.add(() -> {
            started.countDown();
            try {
                Thread.sleep(WAIT);
            } catch (InterruptedException stopped) {
                interrupted.countDown();
            }
            // The late result still comes back after the stop.
            return view("late");
        });

        Disposable reply = loop(defaults()).streamAnswer(turn, isEligible::get).subscribe();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        reply.dispose();

        assertThat(interrupted.await(2, TimeUnit.SECONDS)).as("the call is cancelled").isTrue();
        Thread.sleep(200);
        assertThat(executedRequests).hasSize(1);
        assertThat(invocations).hasSize(1);
    }

    @Test
    void timesOutASummaryStillRunningAtTheOverallDeadline() {
        AtomicBoolean isCancelled = new AtomicBoolean();
        now = ADMITTED_AT.plusSeconds(120).minusMillis(300);
        requestOneCallPerRound(10);
        modelReplies.add(Flux.<AssistantMessage>never().doOnCancel(() -> isCancelled.set(true)));

        assertFails("MODEL_TIMEOUT");

        assertThat(isCancelled).isTrue();
        assertThat(invocations).as("no retry").hasSize(11);
    }

    @Test
    void timesOutDuringAToolCallAndGivesTheCallOnlyTheTimeLeft() {
        now = ADMITTED_AT.plusSeconds(120).minusMillis(200);
        List<Duration> remainingTimes = new ArrayList<>();
        when(toolExecution.execute(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            remainingTimes.add(invocation.getArgument(4));
            try {
                Thread.sleep(WAIT);
            } catch (InterruptedException cancelled) {
                throw ToolErrors.failed();
            }
            return view("late");
        });
        modelReplies.add(Flux.just(toolRequest(call("a", "{}"))));

        assertFails("MODEL_TIMEOUT");

        assertThat(remainingTimes).containsExactly(Duration.ofMillis(200));
        assertThat(invocations).hasSize(1);
    }

    // Helpers

    private static AgentLoopProperties defaults() {
        return new AgentLoopProperties(10, 15, 3, Duration.ofSeconds(120));
    }

    private AgentLoop loop(AgentLoopProperties limits) {
        Clock clock = new Clock() {
            @Override
            public Instant instant() {
                return now;
            }

            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }
        };
        return new AgentLoop(modelInvoker, toolExecution, limits, clock);
    }

    private String readAnswer() {
        return readAnswer(defaults());
    }

    private String readAnswer(AgentLoopProperties limits) {
        List<String> pieces = loop(limits).streamAnswer(turn, isEligible::get).collectList().block(WAIT);
        return String.join("", pieces);
    }

    private void assertFails(String code) {
        assertThatThrownBy(this::readAnswer).isInstanceOfSatisfying(ApiException.class,
                failure -> assertThat(failure.code()).isEqualTo(code));
    }

    private void requestOneCallPerRound(int rounds) {
        IntStream.range(0, rounds).forEach(round -> requestCalls(1));
    }

    private void requestCalls(int count) {
        ToolCall[] calls = IntStream.range(0, count).mapToObj(index -> call("call-" + index, "{}"))
                .toArray(ToolCall[]::new);
        modelReplies.add(Flux.just(toolRequest(calls)));
        IntStream.range(0, count).forEach(index -> toolAnswers.add(succeed("fact")));
    }

    private static Flux<AssistantMessage> finalAnswer(String... pieces) {
        return Flux.fromStream(Arrays.stream(pieces).map(AssistantMessage::new));
    }

    private static AssistantMessage toolRequest(ToolCall... calls) {
        return AssistantMessage.builder().content("").toolCalls(List.of(calls)).build();
    }

    private static ToolCall call(String id, String arguments) {
        return new ToolCall(id, "function", "probe", arguments);
    }

    private static ToolAnswer succeed(String fact) {
        return () -> view(fact);
    }

    private static ToolAnswer fail(ApiException failure) {
        return () -> {
            throw failure;
        };
    }

    private static ToolExecutionView view(String fact) {
        return new ToolExecutionView(UUID.randomUUID(), "probe", "SUCCEEDED", JSON.valueToTree(fact), 1);
    }

    /** The results of the last batch in these messages. */
    private static List<ToolResponse> responsesIn(List<Message> followUpMessages) {
        return followUpMessages.stream().filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast).toList().getLast().getResponses();
    }

    /** The error code of each result in the last batch this invocation was sent; empty for a success. */
    private List<String> errorCodes(int invocation) {
        return responsesIn(invocations.get(invocation).followUpMessages()).stream()
                .map(response -> JSON.readTree(response.responseData()).path("errorCode").asString("")).toList();
    }
}
