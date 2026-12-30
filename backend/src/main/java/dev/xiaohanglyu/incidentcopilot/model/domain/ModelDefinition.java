package dev.xiaohanglyu.incidentcopilot.model.domain;

/**
 * A configured model and the provider that serves it.
 *
 * @param name the identifier sent to the provider
 * @param contextWindow tokens the model accepts, input and output together
 * @param maxOutputTokens tokens it may generate, from 1 to {@code contextWindow}
 */
public record ModelDefinition(String id, ModelProvider provider, String name, String displayName, int contextWindow,
        int maxOutputTokens, String tokenizer, boolean enabled) {

    /**
     * The model and its provider are enabled and no key it needs is missing.
     */
    public boolean isAvailable() {
        return enabled && provider.isAvailable();
    }
}
