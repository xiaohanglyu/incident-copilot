package dev.xiaohanglyu.incidentcopilot.chat.dto;

import dev.xiaohanglyu.incidentcopilot.model.domain.ModelDefinition;

/**
 * A model a project member can chat with. Shows nothing of its provider or limits.
 */
public record ChatModelView(String id, String displayName) {

    public static ChatModelView from(ModelDefinition model) {
        return new ChatModelView(model.id(), model.displayName());
    }
}
