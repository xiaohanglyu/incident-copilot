package dev.xiaohanglyu.incidentcopilot.model.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;

/**
 * The Spring AI client for each configured model, built on first use from
 * {@code models.yml} and kept for the next call.
 *
 * <p>Each client reaches only its provider's base URL, with that provider's key, and
 * asks for the model's provider-facing name and output limit. Retries are off, so one
 * call is one request. A keyless provider gets an empty key, which sends no
 * {@code Authorization} header and stops Spring AI from falling back to an
 * {@code OPENAI_API_KEY} environment variable. Observations are off, so no prompt or
 * reply reaches a trace. Stopping a reply hangs up on the provider: see
 * {@link CallCancellingInterceptor}.
 *
 * <p>The OpenAI client prints every request and response, prompts, replies, and keys
 * included, when {@code OPENAI_LOG} is set. The backend refuses to start with it.
 */
@Component
public class ProviderChatModels {

    static final String OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE";
    static final String WIRE_LOG_VARIABLE = "OPENAI_LOG";

    private final Map<String, ModelProperties.Provider> providersById;
    private final ModelInvocationProperties invocation;
    private final ConcurrentMap<String, ChatModel> chatModelsByModelId = new ConcurrentHashMap<>();

    public ProviderChatModels(ModelProperties properties, ModelInvocationProperties invocation) {
        requireNoWireLogging(System.getenv());

        this.providersById = properties.providers().stream()
                .collect(Collectors.toUnmodifiableMap(ModelProperties.Provider::id, Function.identity()));
        this.invocation = invocation;
    }

    static void requireNoWireLogging(Map<String, String> environment) {
        if (environment.containsKey(WIRE_LOG_VARIABLE)) {
            throw new IllegalStateException("Unset " + WIRE_LOG_VARIABLE
                    + ": it makes the model client print prompts, replies, and keys");
        }
    }

    /**
     * Whether the backend knows how to call the model's provider.
     */
    public boolean isSupported(ModelDefinition model) {
        return OPENAI_COMPATIBLE.equals(model.provider().type());
    }

    public ChatModel chatModelFor(ModelDefinition model) {
        if (!isSupported(model)) {
            throw new IllegalArgumentException("Unsupported provider type for model " + model.id());
        }
        return chatModelsByModelId.computeIfAbsent(model.id(), id -> build(model));
    }

    private ChatModel build(ModelDefinition model) {
        ModelProperties.Provider provider = providersById.get(model.provider().id());
        String apiKey = provider.hasDeclaredApiKey() ? provider.apiKey() : "";

        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .baseUrl(provider.baseUrl())
                .apiKey(apiKey)
                .model(model.name())
                .maxTokens(model.maxOutputTokens())
                .timeout(invocation.timeout())
                .maxRetries(0)
                .build();

        return OpenAiChatModel.builder()
                .options(options)
                .observationRegistry(ObservationRegistry.NOOP)
                .httpClientBuilderCustomizer(http -> http.interceptor(new ThreadNameMaskingInterceptor())
                        .interceptor(new CallCancellingInterceptor()))
                .build();
    }
}
