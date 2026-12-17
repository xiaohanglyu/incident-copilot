package dev.xiaohanglyu.incidentcopilot.model.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderChatModels;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConversationTurn;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

/**
 * Sends one prompt to one model, as a complete reply or as a stream of text.
 *
 * <p>The provider receives the call's system prompt and earlier turns, if any, then the new
 * user message: no tools or caller identity. Every call has the configured deadline,
 * covering the whole stream. A call that fails, times out, or is cancelled is never retried or sent to
 * another model.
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

    public boolean isSupported(ModelDefinition model) {
        return providerChatModels.isSupported(model);
    }

    /** The whole reply. The client's own deadline, equal to the call's, ends a slow request. */
    public String complete(ModelCall call) {
        long startedAt = System.nanoTime();

        try {
            ChatResponse response = providerChatModels.chatModelFor(call.model()).call(promptOf(call));
            Generation result = response == null ? null : response.getResult();
            if (result == null) {
                throw new InvalidModelResponseException();
            }

            String text = result.getOutput().getText();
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
        return Flux.defer(() -> {
            long startedAt = System.nanoTime();
            Mono<Long> deadline = Mono.delay(timeout).cache();
            AtomicBoolean isFinished = new AtomicBoolean();

            return providerChatModels.chatModelFor(call.model()).stream(promptOf(call))
                    .doOnNext(response -> isFinished.compareAndSet(false, hasFinishReason(response)))
                    .concatWith(Mono.defer(() -> isFinished.get() ? Mono.empty()
                            : Mono.error(new InvalidModelResponseException())))
                    .timeout(deadline, piece -> deadline)
                    .mapNotNull(ModelInvoker::textOf)
                    .filter(text -> !text.isEmpty())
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
        Generation result = response.getResult();
        return result != null && result.getMetadata().getFinishReason() != null;
    }

    private static String textOf(ChatResponse response) {
        Generation result = response.getResult();
        return result == null ? null : result.getOutput().getText();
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

    /** A reply with no result to read. */
    private static final class InvalidModelResponseException extends RuntimeException {

        InvalidModelResponseException() {
            super("The provider returned no result", null, false, false);
        }
    }
}
