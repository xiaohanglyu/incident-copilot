package dev.xiaohanglyu.incidentcopilot.model.dto;

import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;

/** A model in API responses. */
public record ModelView(String id, String providerId, String name, String displayName, int contextWindow,
        int maxOutputTokens, String tokenizer, boolean enabled, boolean available) {

    public static ModelView from(ModelDefinition model) {
        return new ModelView(model.id(), model.provider().id(), model.name(), model.displayName(),
                model.contextWindow(), model.maxOutputTokens(), model.tokenizer(), model.enabled(),
                model.isAvailable());
    }
}
