package dev.xiaohanglyu.incidentcopilot.model.client;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Model;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import dev.xiaohanglyu.incidentcopilot.model.service.ModelRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;

class ProviderChatModelsTest {

    private static final String KEY = "sk-synthetic-chat-models-key";

    private final ModelProperties properties = new ModelProperties(List.of(
            new Provider("keyed", "Keyed", "OPENAI_COMPATIBLE", "https://keyed.example.com/v1", KEY, true,
                    List.of(new Model("keyed-chat", "provider-model-name", "Keyed Chat", 131072, 4096, "t", true))),
            new Provider("local", "Local", "OPENAI_COMPATIBLE", "http://localhost:8080/v1", null, true,
                    List.of(new Model("local-chat", "local.gguf", "Local Chat", 8192, 8192, "t", true))),
            new Provider("other", "Other", "ANOTHER_PROTOCOL", "https://other.example.com/v1", null, true,
                    List.of(new Model("other-chat", "other", "Other Chat", 8192, 1024, "t", true)))));
    private final ModelRegistry registry = new ModelRegistry(properties);
    private final ProviderChatModels chatModels = new ProviderChatModels(properties,
            new ModelInvocationProperties(Duration.ofSeconds(45)));

    @Test
    void buildsAClientForTheModelsProviderNameAndLimitWithoutRetries() {
        OpenAiChatOptions options = optionsOf("keyed-chat");

        assertThat(options.getBaseUrl()).isEqualTo("https://keyed.example.com/v1");
        assertThat(options.getApiKey()).isEqualTo(KEY);
        assertThat(options.getModel()).isEqualTo("provider-model-name");
        assertThat(options.getMaxTokens()).isEqualTo(4096);
        assertThat(options.getMaxRetries()).isZero();
        assertThat(options.getTimeout()).isEqualTo(Duration.ofSeconds(45));
        assertThat(options.getToolCallbacks()).isNullOrEmpty();
    }

    @Test
    void givesAKeylessProviderAnEmptyKeySoNoneIsSentOrTakenFromTheEnvironment() {
        assertThat(optionsOf("local-chat").getApiKey()).isEmpty();
    }

    @Test
    void reusesTheClientOfAModel() {
        assertThat(chatModels.chatModelFor(model("local-chat"))).isSameAs(chatModels.chatModelFor(model("local-chat")));
        assertThat(chatModels.chatModelFor(model("local-chat"))).isNotSameAs(chatModels.chatModelFor(model("keyed-chat")));
    }

    @Test
    void supportsOnlyOpenAiCompatibleProviders() {
        assertThat(chatModels.isSupported(model("keyed-chat"))).isTrue();
        assertThat(chatModels.isSupported(model("other-chat"))).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> chatModels.chatModelFor(model("other-chat")));
    }

    @Test
    void refusesToStartWhenTheClientWouldLogItsTraffic() {
        assertThatIllegalStateException()
                .isThrownBy(() -> ProviderChatModels.requireNoWireLogging(Map.of("OPENAI_LOG", "debug")))
                .withMessageContaining("OPENAI_LOG");
        assertThatNoException().isThrownBy(() -> ProviderChatModels.requireNoWireLogging(Map.of("PATH", "/bin")));
    }

    private OpenAiChatOptions optionsOf(String modelId) {
        return ((OpenAiChatModel) chatModels.chatModelFor(model(modelId))).getOptions();
    }

    private ModelDefinition model(String id) {
        return registry.findModel(id).orElseThrow();
    }
}
