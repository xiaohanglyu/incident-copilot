package dev.xiaohanglyu.incidentcopilot.model.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderChatModels;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.domain.CredentialStatus;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConversationTurn;
import dev.xiaohanglyu.incidentcopilot.model.domain.ConversationTurn.TurnRole;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelCall;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelProvider;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import reactor.core.publisher.Flux;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelInvokerTest {

    private static final ModelDefinition MODEL = new ModelDefinition("primary-chat",
            new ModelProvider("primary", "Primary", "OPENAI_COMPATIBLE", true, CredentialStatus.NOT_REQUIRED),
            "provider-name", "Primary Chat", 8192, 512, "t", true);
    private static final ModelCall CALL = new ModelCall(MODEL, "Explain\nthis", UUID.randomUUID(), UUID.randomUUID());

    private final List<Prompt> prompts = new ArrayList<>();

    @Test
    void sendsExactlyOneUserMessageAndReturnsTheWholeReply() {
        ModelInvoker invoker = invoker(prompt -> reply("All good.", "STOP"), prompt -> Flux.empty());

        assertThat(invoker.complete(CALL)).isEqualTo("All good.");

        assertThat(prompts).hasSize(1);
        List<Message> messages = prompts.getFirst().getInstructions();
        assertThat(messages).hasSize(1);
        assertThat(messages.getFirst()).isInstanceOf(UserMessage.class);
        assertThat(messages.getFirst().getText()).isEqualTo("Explain\nthis");
    }

    @Test
    void sendsTheEarlierTurnsInOrderBeforeTheNewPrompt() {
        ModelInvoker invoker = invoker(prompt -> reply("Check the pool.", "STOP"), prompt -> Flux.empty());
        ModelCall call = new ModelCall(MODEL, null, List.of(new ConversationTurn(TurnRole.USER, "Why slow?"),
                new ConversationTurn(TurnRole.ASSISTANT, "The database.")), "What next?", UUID.randomUUID(),
                UUID.randomUUID());

        invoker.complete(call);

        List<Message> messages = prompts.getFirst().getInstructions();
        assertThat(messages).extracting(Message::getText).containsExactly("Why slow?", "The database.", "What next?");
        assertThat(messages.get(0)).isInstanceOf(UserMessage.class);
        assertThat(messages.get(1)).isInstanceOf(AssistantMessage.class);
        assertThat(messages.get(2)).isInstanceOf(UserMessage.class);
        assertThat(call.toString()).doesNotContain("Why slow?", "The database.", "What next?");
    }

    @Test
    void sendsTheSystemPromptFirstInBothModes() {
        ModelInvoker invoker = invoker(prompt -> reply("Check the pool.", "STOP"),
                prompt -> Flux.just(reply("Check the pool.", "STOP")));
        ModelCall call = new ModelCall(MODEL, "Separate facts from hypotheses.",
                List.of(new ConversationTurn(TurnRole.USER, "Incident data")), "What next?", UUID.randomUUID(),
                UUID.randomUUID());

        invoker.complete(call);
        invoker.stream(call).collectList().block();

        assertThat(prompts).hasSize(2);
        for (Prompt prompt : prompts) {
            List<Message> messages = prompt.getInstructions();
            assertThat(messages).extracting(Message::getText)
                    .containsExactly("Separate facts from hypotheses.", "Incident data", "What next?");
            assertThat(messages.get(0)).isInstanceOf(SystemMessage.class);
            assertThat(messages.get(1)).isInstanceOf(UserMessage.class);
            assertThat(messages.get(2)).isInstanceOf(UserMessage.class);
        }
        assertThat(call.toString()).doesNotContain("Separate facts", "Incident data");
    }

    @Test
    void treatsAReplyWithoutAResultAsAProviderError() {
        ModelInvoker invoker = invoker(prompt -> new ChatResponse(List.of()), prompt -> Flux.empty());

        assertFails(() -> invoker.complete(CALL), ModelErrors.MODEL_PROVIDER_ERROR);
    }

    @Test
    void translatesAFailedCall() {
        ModelInvoker invoker = invoker(prompt -> {
            throw new IllegalStateException("provider detail");
        }, prompt -> Flux.empty());

        assertFails(() -> invoker.complete(CALL), ModelErrors.MODEL_PROVIDER_ERROR);
    }

    @Test
    void streamsTheNonEmptyPiecesInOrder() {
        ModelInvoker invoker = invoker(prompt -> reply("", "STOP"), prompt -> Flux.just(reply("Requests ", null),
                reply("", null), reply("are back.", null), reply("", "STOP")));

        assertThat(invoker.stream(CALL).collectList().block()).containsExactly("Requests ", "are back.");
    }

    @Test
    void failsAStreamThatEndsWithoutAFinishReason() {
        ModelInvoker invoker = invoker(prompt -> reply("", "STOP"), prompt -> Flux.just(reply("Cut ", null)));
        List<String> pieces = new ArrayList<>();

        assertFails(() -> invoker.stream(CALL).doOnNext(pieces::add).blockLast(), ModelErrors.MODEL_PROVIDER_ERROR);
        assertThat(pieces).containsExactly("Cut ");
    }

    @Test
    void endsAStreamPastItsDeadlineAndCancelsTheProviderStream() {
        AtomicBoolean isCancelled = new AtomicBoolean();
        ModelInvoker invoker = invoker(Duration.ofMillis(300), prompt -> reply("", "STOP"),
                prompt -> Flux.interval(Duration.ofMillis(100)).map(tick -> reply("tick ", null))
                        .doOnCancel(() -> isCancelled.set(true)));
        List<String> pieces = new ArrayList<>();

        assertFails(() -> invoker.stream(CALL).doOnNext(pieces::add).blockLast(), ModelErrors.MODEL_TIMEOUT);
        assertThat(pieces).as("pieces kept arriving, but the deadline covers the whole stream").hasSizeBetween(1, 3);
        assertThat(isCancelled).isTrue();
    }

    @Test
    void cancelsTheProviderStreamWhenTheCallerCancels() {
        AtomicBoolean isCancelled = new AtomicBoolean();
        ModelInvoker invoker = invoker(prompt -> reply("", "STOP"),
                prompt -> Flux.concat(Flux.just(reply("First", null)), Flux.<ChatResponse>never())
                        .doOnCancel(() -> isCancelled.set(true)));

        assertThat(invoker.stream(CALL).blockFirst()).isEqualTo("First");
        assertThat(isCancelled).isTrue();
    }

    @Test
    void declaresToolsForADecisionAndPassesOnTheRequestsWithoutRunningThem() {
        ToolCall requested = new ToolCall("call-1", "function", "probe", "{}");
        AssistantMessage request = AssistantMessage.builder().content("").toolCalls(List.of(requested)).build();
        ModelInvoker invoker = invoker(prompt -> reply("", "STOP"), prompt -> Flux.just(new ChatResponse(List.of(
                new Generation(request, ChatGenerationMetadata.builder().finishReason("TOOL_CALLS").build())))));

        List<AssistantMessage> messages = invoker.streamDecision(CALL, List.of(new UserMessage("Evaluate.")),
                List.of(new DefaultToolDefinition("probe", "Reads.", "{}"))).collectList().block();

        assertThat(messages).hasSize(1);
        assertThat(messages.getFirst().getToolCalls()).containsExactly(requested);
        Prompt prompt = prompts.getFirst();
        assertThat(prompt.getInstructions()).extracting(Message::getText).containsExactly("Explain\nthis", "Evaluate.");
        ToolCallingChatOptions options = (ToolCallingChatOptions) prompt.getOptions();
        assertThat(options.getModel()).as("the model's own options are kept").isEqualTo("provider-name");
        assertThat(options.getToolCallbacks()).extracting(tool -> tool.getToolDefinition().name())
                .containsExactly("probe");
        assertThatThrownBy(() -> options.getToolCallbacks().getFirst().call("{}"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void declaresNoToolsForASummary() {
        ModelInvoker invoker = invoker(prompt -> reply("", "STOP"), prompt -> Flux.just(reply("Done.", "STOP")));

        invoker.streamDecision(CALL, List.of(), List.of()).collectList().block();

        assertThat(prompts.getFirst().getOptions()).as("null means the model's own options").isNull();
    }

    private ModelInvoker invoker(Function<Prompt, ChatResponse> call, Function<Prompt, Flux<ChatResponse>> stream) {
        return invoker(Duration.ofSeconds(5), call, stream);
    }

    private ModelInvoker invoker(Duration timeout, Function<Prompt, ChatResponse> call,
            Function<Prompt, Flux<ChatResponse>> stream) {
        ModelInvocationProperties invocation = new ModelInvocationProperties(timeout);
        ChatModel chatModel = new ChatModel() {
            @Override
            public ChatOptions getOptions() {
                return ToolCallingChatOptions.builder().model("provider-name").build();
            }

            @Override
            public ChatResponse call(Prompt prompt) {
                prompts.add(prompt);
                return call.apply(prompt);
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                prompts.add(prompt);
                return stream.apply(prompt);
            }
        };
        ProviderChatModels providerChatModels = new ProviderChatModels(new ModelProperties(List.of()), invocation) {
            @Override
            public ChatModel chatModelFor(ModelDefinition model) {
                return chatModel;
            }
        };
        return new ModelInvoker(providerChatModels, invocation);
    }

    private static ChatResponse reply(String text, String finishReason) {
        ChatGenerationMetadata metadata = ChatGenerationMetadata.builder().finishReason(finishReason).build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text), metadata)));
    }

    private static void assertFails(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo(code));
    }
}
