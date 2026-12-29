package dev.xiaohanglyu.incidentcopilot.model.service;

import java.time.Duration;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.client.ProviderChatModels;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelInvocationProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Model;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;
import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelCallabilityTest {

    private final ModelProperties properties = new ModelProperties(List.of(
            new Provider("keyed", "Keyed", "OPENAI_COMPATIBLE", "https://keyed.example.com/v1", "sk-synthetic", true,
                    List.of(model("keyed-chat", true), model("disabled-chat", false))),
            new Provider("keyless", "Keyless", "OPENAI_COMPATIBLE", "http://keyless.example.com/v1", null, true,
                    List.of(model("keyless-chat", true))),
            new Provider("missing-key", "Missing key", "OPENAI_COMPATIBLE", "https://missing.example.com/v1", "", true,
                    List.of(model("missing-key-chat", true))),
            new Provider("disabled", "Disabled", "OPENAI_COMPATIBLE", "http://disabled.example.com/v1", null, false,
                    List.of(model("disabled-provider-chat", true))),
            new Provider("unsupported", "Unsupported", "ANOTHER_PROTOCOL", "https://unsupported.example.com/v1", null,
                    true, List.of(model("unsupported-chat", true)))));
    private final ModelRegistry modelRegistry = new ModelRegistry(properties);
    private final ModelCallability modelCallability = new ModelCallability(modelRegistry,
            new ProviderChatModels(properties, new ModelInvocationProperties(Duration.ofSeconds(5))));

    @ParameterizedTest
    @ValueSource(strings = { "keyed-chat", "keyless-chat" })
    void acceptsAnAvailableModelOfASupportedProviderType(String modelId) {
        ModelDefinition model = definition(modelId);

        assertThat(modelCallability.isCallable(model)).isTrue();
        assertThatCode(() -> modelCallability.requireCallable(model)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "disabled-chat", "disabled-provider-chat", "missing-key-chat", "unsupported-chat" })
    void refusesAModelThatIsUnavailableOrUnsupported(String modelId) {
        ModelDefinition model = definition(modelId);

        assertThat(modelCallability.isCallable(model)).isFalse();
        assertThatThrownBy(() -> modelCallability.requireCallable(model)).isInstanceOfSatisfying(ApiException.class,
                exception -> assertThat(exception.code()).isEqualTo("MODEL_UNAVAILABLE"));
    }

    @Test
    void listsOnlyCallableModelsById() {
        assertThat(modelCallability.listCallableModels()).extracting(ModelDefinition::id)
                .containsExactly("keyed-chat", "keyless-chat");
    }

    @Test
    void leavesTheAvailabilityOfAnUnsupportedModelUnchanged() {
        assertThat(modelRegistry.getModel("unsupported-chat").available()).isTrue();
    }

    private ModelDefinition definition(String modelId) {
        return modelRegistry.findModel(modelId).orElseThrow();
    }

    private static Model model(String id, boolean enabled) {
        return new Model(id, id + "-name", id + " display", 8192, 512, "tokenizer", enabled);
    }
}
