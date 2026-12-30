package dev.xiaohanglyu.incidentcopilot.model.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.validation.annotation.Validated;

/**
 * The model providers and models in {@code models.yml}, bound once at startup.
 *
 * <p>{@link ModelConfigurationRules} checks them before the application starts. Its
 * errors name the setting and the reason, never the value, so a key or a URL with
 * credentials in it cannot reach the startup log. For the same reason
 * {@link Provider#toString()} leaves the key out.
 *
 * @param providers the configured providers; none is a valid, empty registry
 */
@Validated
@ConfigurationProperties("incident-copilot.ai")
public record ModelProperties(List<Provider> providers) implements Validator {

    public ModelProperties {
        providers = providers == null ? List.of() : List.copyOf(providers);
    }

    /**
     * One endpoint and the models it serves.
     *
     * @param id stable identifier, unique among providers
     * @param name label shown to admins
     * @param type how the backend talks to the endpoint, such as {@code OPENAI_COMPATIBLE}
     * @param baseUrl the endpoint; its key is sent only here
     * @param apiKey the endpoint's key. Leave the setting out for a keyless endpoint. A
     *        declared key that resolves to nothing makes the provider unavailable.
     * @param enabled {@code false} takes the provider and all its models out of use
     * @param models the models this endpoint serves
     */
    public record Provider(String id, String name, String type, String baseUrl, String apiKey,
            @DefaultValue("true") boolean enabled, List<Model> models) {

        public Provider {
            models = models == null ? List.of() : List.copyOf(models);
        }

        public boolean hasDeclaredApiKey() {
            return apiKey != null;
        }

        @Override
        public String toString() {
            return "Provider[id=" + id + ", name=" + name + ", type=" + type + ", enabled=" + enabled + ", models="
                    + models + "]";
        }
    }

    /**
     * One model of a provider.
     *
     * @param id stable identifier, unique across all providers. Never reuse a retired ID.
     * @param name the identifier sent to the provider; providers may share a name
     * @param displayName label shown to admins
     * @param contextWindow the most tokens the model accepts, input and output together
     * @param maxOutputTokens the most tokens it generates, at most {@code contextWindow}
     * @param tokenizer the tokenizer that counts this model's tokens
     * @param enabled {@code false} takes the model out of use
     */
    public record Model(String id, String name, String displayName, Integer contextWindow, Integer maxOutputTokens,
            String tokenizer, @DefaultValue("true") boolean enabled) {
    }

    @Override
    public boolean supports(Class<?> type) {
        return ModelProperties.class.isAssignableFrom(type);
    }

    @Override
    public void validate(Object target, Errors errors) {
        for (String violation : ModelConfigurationRules.violations((ModelProperties) target)) {
            // An object error, not a field error: Spring would print a field's value.
            errors.reject("invalid-model-configuration", violation);
        }
    }
}
