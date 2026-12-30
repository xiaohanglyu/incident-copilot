package dev.xiaohanglyu.incidentcopilot.model.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderChatModels;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConversationTurn;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

/**
 * Sends one prompt to one model, as a complete reply or as a stream of text.
 *
 * <p>The provider receives the call's system prompt and earlier turns, if any, then the new
 * user message, and never the caller's identity. Only an agent loop's decision declares
 * tools. Every call has the configured deadline, covering the whole stream. A call that
 * fails, times out, or is cancelled is never retried or sent to another model.
 *
 * <p>Each call is logged with its model, project, user, outcome, and duration, never
 * with the prompt, the reply, or a provider's error message.
 */
@Service
public class ModelInvoker {

    private static final Logger log = LoggerFactory.getLogger(ModelInvoker.class);

    private final ProviderChatModels providerChatModels;
    private final Duration timeout;

    public ModelInvoker(ProviderChatModels providerChatModels, ModelInvocationProperties invocation) {
        this.providerChatModels = providerChatModels;
        this.timeout = invocation.timeout();
    }

    /**
     * The whole reply. The client's own deadline, equal to the call's, ends a slow request.
     */
    public String complete(ModelCall call) {
        long startedAt = System.nanoTime();

        try {
            ChatResponse response = providerChatModels.chatModelFor(call.model()).call(promptOf(call));
            Generation generation = response == null ? null : response.getResult();

            if (generation == null) {
                throw new InvalidModelResponseException();
            }

            String text = generation.getOutput().getText();
            logOutcome(call, "COMPLETED", startedAt);
            return text == null ? "" : text;
        } catch (RuntimeException failure) {
            throw fail(call, failure, startedAt);
        }
    }

    /**
     * The reply's text in pieces, in order. Cancelling the subscription closes the
     * provider connection. Past the deadline the stream fails with {@code MODEL_TIMEOUT}
     * and the provider connection is closed; text that arrives later is dropped. A stream
     * that ends without saying why it finished is an invalid response, not a reply.
     */
    public Flux<String> stream(ModelCall call) {
        return streamResponses(call, chatModel -> promptOf(call))
                .mapNotNull(AssistantMessage::getText)
                .filter(text -> !text.isEmpty());
    }

    /**
     * One decision of an agent loop: the call's messages, then what followed them in this
     * turn. The messages arrive in order, each with a piece of text, complete tool requests,
     * or both. The model may only request the declared tools: this class never runs one.
     * Deadline, cancellation, and failures are as in {@link #stream}.
     */
    public Flux<AssistantMessage> streamDecision(ModelCall call, List<Message> followUpMessages,
            List<ToolDefinition> tools) {
        return streamResponses(call, chatModel -> {
            List<Message> messages = new ArrayList<>(promptOf(call).getInstructions());
            messages.addAll(followUpMessages);
            return new Prompt(messages, declareTools(chatModel, tools));
        });
    }

    private Flux<AssistantMessage> streamResponses(ModelCall call, Function<ChatModel, Prompt> prompt) {
        return Flux.defer(() -> {
            long startedAt = System.nanoTime();
            Mono<Long> deadline = Mono.delay(timeout).cache();
            AtomicBoolean isFinished = new AtomicBoolean();

            ChatModel chatModel = providerChatModels.chatModelFor(call.model());
            return chatModel.stream(prompt.apply(chatModel))
                    .doOnNext(response -> isFinished.compareAndSet(false, hasFinishReason(response)))
                    .concatWith(Mono.defer(() -> isFinished.get() ? Mono.empty()
                            : Mono.error(new InvalidModelResponseException())))
                    .timeout(deadline, piece -> deadline)
                    .mapNotNull(ModelInvoker::messageOf)
                    .onErrorMap(error -> fail(call, error, startedAt))
                    .doFinally(signal -> {
                        if (signal == SignalType.ON_COMPLETE) {
                            logOutcome(call, "COMPLETED", startedAt);
                        } else if (signal == SignalType.CANCEL) {
                            logOutcome(call, "CANCELLED", startedAt);
                        }
                    });
        });
    }

    private static Prompt promptOf(ModelCall call) {
        List<Message> messages = new ArrayList<>();

        if (call.systemPrompt() != null) {
            messages.add(new SystemMessage(call.systemPrompt()));
        }
        for (ConversationTurn turn : call.earlierTurns()) {
            messages.add(switch (turn.role()) {
                case USER -> new UserMessage(turn.content());
                case ASSISTANT -> new AssistantMessage(turn.content());
            });
        }
        messages.add(new UserMessage(call.prompt()));
        return new Prompt(messages);
    }

    private static boolean hasFinishReason(ChatResponse response) {
        Generation generation = response.getResult();
        return generation != null && generation.getMetadata().getFinishReason() != null;
    }

    private static AssistantMessage messageOf(ChatResponse response) {
        Generation generation = response.getResult();
        return generation == null ? null : generation.getOutput();
    }

    // The model's own options plus these tools, or null, which means its own options alone.
    private static ChatOptions declareTools(ChatModel chatModel, List<ToolDefinition> tools) {
        if (tools.isEmpty()) {
            return null;
        }
        ToolCallingChatOptions options = (ToolCallingChatOptions) chatModel.getOptions();
        return options.mutate()
                .toolCallbacks(tools.stream().<ToolCallback>map(DeclaredTool::new).toList())
                .build();
    }

    // Tells the provider about a tool. Spring AI asks for a callback, but the agent loop runs the calls.
    private record DeclaredTool(ToolDefinition definition) implements ToolCallback {

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public String call(String toolInput) {
            throw new UnsupportedOperationException("The agent loop runs tool calls");
        }
    }

    private ApiException fail(ModelCall call, Throwable failure, long startedAt) {
        ApiException translated = ModelFailures.translate(failure);
        log.warn("Model call failed: model={} provider={} projectId={} userId={} code={} durationMs={} cause={}",
                call.model().id(), call.model().provider().id(), call.projectId(), call.userId(), translated.code(),
                elapsedMillis(startedAt), ModelFailures.describe(failure));
        return translated;
    }

    private static void logOutcome(ModelCall call, String outcome, long startedAt) {
        log.info("Model call {}: model={} provider={} projectId={} userId={} durationMs={}", outcome,
                call.model().id(), call.model().provider().id(), call.projectId(), call.userId(),
                elapsedMillis(startedAt));
    }

    private static long elapsedMillis(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    // A reply with no result to read.
    private static final class InvalidModelResponseException extends RuntimeException {

        InvalidModelResponseException() {
            super("The provider returned no result", null, false, false);
        }
    }
}
