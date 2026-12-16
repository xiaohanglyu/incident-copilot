package dev.xiaohanglyu.incidentcopilot.model.config;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Model;
import dev.xiaohanglyu.incidentcopilot.model.config.ModelProperties.Provider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ModelConfigurationRulesTest {

    private static final String SYNTHETIC_KEY = "sk-synthetic-0123456789";
    private static final String FIRST = "incident-copilot.ai.providers[0]";

    @Test
    void acceptsAnEmptyConfiguration() {
        assertThat(ModelConfigurationRules.violations(new ModelProperties(null))).isEmpty();
        assertThat(ModelConfigurationRules.violations(new ModelProperties(List.of()))).isEmpty();
    }

    @Test
    void acceptsAProviderWithoutModels() {
        assertThat(violations(provider("primary", "https://models.example.com/v1", SYNTHETIC_KEY, List.of()))).isEmpty();
    }

    @Test
    void acceptsTheSameModelNameAtTwoProvidersUnderDistinctIds() {
        Provider first = provider("first", "https://one.example.com/v1", SYNTHETIC_KEY,
                List.of(model("first-chat", "shared-name", 8192, 1024)));
        Provider second = provider("second", "https://two.example.com/v1", null,
                List.of(model("second-chat", "shared-name", 131072, 8192)));

        assertThat(ModelConfigurationRules.violations(new ModelProperties(List.of(first, second)))).isEmpty();
    }

    @Test
    void rejectsDuplicateProviderIds() {
        Provider first = provider("same", "https://one.example.com/v1", null, List.of());
        Provider second = provider("same", "https://two.example.com/v1", null, List.of());

        assertThat(ModelConfigurationRules.violations(new ModelProperties(List.of(first, second)))).containsExactly(
                "incident-copilot.ai.providers[1].id: must be unique; " + FIRST + ".id has the same value");
    }

    @Test
    void rejectsDuplicateModelIdsAcrossProviders() {
        Provider first = provider("first", "https://one.example.com/v1", null, List.of(model("chat", "a", 10, 5)));
        Provider second = provider("second", "https://two.example.com/v1", null, List.of(model("chat", "b", 10, 5)));

        assertThat(ModelConfigurationRules.violations(new ModelProperties(List.of(first, second)))).containsExactly(
                "incident-copilot.ai.providers[1].models[0].id: must be unique; " + FIRST
                        + ".models[0].id has the same value");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void rejectsBlankProviderFields(String blank) {
        Provider provider = new Provider(blank, blank, blank, "https://models.example.com/v1", null, true, List.of());

        assertThat(violations(provider)).containsExactly(FIRST + ".id: must not be blank",
                FIRST + ".name: must not be blank", FIRST + ".type: must not be blank");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void rejectsBlankModelFields(String blank) {
        Model model = new Model(blank, blank, blank, 10, 5, blank, true);

        assertThat(violations(provider("primary", "https://models.example.com/v1", null, List.of(model)))).containsExactly(
                FIRST + ".models[0].id: must not be blank", FIRST + ".models[0].name: must not be blank",
                FIRST + ".models[0].display-name: must not be blank", FIRST + ".models[0].tokenizer: must not be blank");
    }

    @ParameterizedTest
    @CsvSource({ "1, 1", "8192, 8192", "131072, 8192", "2147483647, 1" })
    void acceptsOutputLimitsFromOneUpToTheContextWindow(int contextWindow, int maxOutputTokens) {
        assertThat(violations(providerWith(model("chat", "chat", contextWindow, maxOutputTokens)))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "8192, 8193, max-output-tokens: must not exceed context-window",
            "1, 2, max-output-tokens: must not exceed context-window",
            "8192, 0, max-output-tokens: must be at least 1 token",
            "8192, -1, max-output-tokens: must be at least 1 token",
            "8192, null, max-output-tokens: must be set",
            "0, 1, context-window: must be at least 1 token",
            "-5, 1, context-window: must be at least 1 token",
            "null, 1, context-window: must be set" })
    void rejectsInvalidTokenLimits(Integer contextWindow, Integer maxOutputTokens, String reason) {
        Model model = new Model("chat", "chat", "Chat", contextWindow, maxOutputTokens, "tokenizer", true);

        assertThat(violations(providerWith(model))).containsExactly(FIRST + ".models[0]." + reason);
    }

    @Test
    void rejectsAContextWindowAndOutputLimitThatAreBothMissing() {
        Model model = new Model("chat", "chat", "Chat", null, null, "tokenizer", true);

        assertThat(violations(providerWith(model))).containsExactly(FIRST + ".models[0].context-window: must be set",
                FIRST + ".models[0].max-output-tokens: must be set");
    }

    @ParameterizedTest
    @ValueSource(strings = { "https://models.example.com/v1", "https://models.example.com", "https://10.0.0.5:8443/v1",
            "HTTPS://models.example.com/v1" })
    void acceptsHttpsUrlsForCredentialedEndpoints(String url) {
        assertThat(violations(provider("primary", url, SYNTHETIC_KEY, List.of()))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://localhost:11434/v1", "http://ollama:11434", "https://models.example.com/v1" })
    void acceptsHttpOrHttpsForKeylessEndpoints(String url) {
        assertThat(violations(provider("local", url, null, List.of()))).isEmpty();
    }

    @Test
    void requiresHttpsWhenTheProviderHasAKey() {
        assertThat(violations(provider("primary", "http://models.example.com/v1", SYNTHETIC_KEY, List.of())))
                .containsExactly(FIRST + ".base-url: must use https when the provider has an api-key");
    }

    @Test
    void requiresHttpsEvenWhenTheDeclaredKeyIsEmpty() {
        assertThat(violations(provider("primary", "http://models.example.com/v1", "", List.of())))
                .containsExactly(FIRST + ".base-url: must use https when the provider has an api-key");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", value = {
            "null                                     | must be set",
            "'  '                                     | must be set",
            "models.example.com/v1                    | must be an absolute http or https URL",
            "/v1                                      | must be an absolute http or https URL",
            "ftp://models.example.com/v1              | must be an absolute http or https URL",
            "https://models.example.com/v1?key=abc    | must not have a query",
            "https://models.example.com/v1#part       | must not have a fragment",
            "https:///v1                              | must name a host",
            "https://exa mple.com/v1                  | must be a valid absolute URL" })
    void rejectsInvalidBaseUrls(String url, String reason) {
        assertThat(violations(provider("primary", url, null, List.of()))).containsExactly(FIRST + ".base-url: " + reason);
    }

    @Test
    void rejectsCredentialsInTheUrlWithoutRepeatingThem() {
        String url = "https://user:" + SYNTHETIC_KEY + "@models.example.com/v1";

        List<String> violations = violations(provider("primary", url, null, List.of()));

        assertThat(violations).containsExactly(FIRST + ".base-url: must not contain credentials; set api-key instead");
        assertThat(String.join("\n", violations)).doesNotContain(SYNTHETIC_KEY);
    }

    @Test
    void neverRepeatsAKeyInAnyViolation() {
        Provider provider = new Provider(" ", " ", " ", "http://user:" + SYNTHETIC_KEY + "@x/v1?" + SYNTHETIC_KEY,
                SYNTHETIC_KEY, true, List.of(new Model(" ", " ", " ", 0, 0, " ", true)));

        List<String> violations = violations(provider);

        assertThat(violations).hasSizeGreaterThan(5);
        assertThat(String.join("\n", violations)).doesNotContain(SYNTHETIC_KEY);
        assertThat(provider.toString()).doesNotContain(SYNTHETIC_KEY);
    }

    private static List<String> violations(Provider provider) {
        return ModelConfigurationRules.violations(new ModelProperties(List.of(provider)));
    }

    private static Provider providerWith(Model model) {
        return provider("primary", "https://models.example.com/v1", null, List.of(model));
    }

    static Provider provider(String id, String url, String apiKey, List<Model> models) {
        return new Provider(id, id + " provider", "OPENAI_COMPATIBLE", url, apiKey, true, models);
    }

    static Model model(String id, String name, int contextWindow, int maxOutputTokens) {
        return new Model(id, name, id + " display", contextWindow, maxOutputTokens, "example-tokenizer", true);
    }
}
