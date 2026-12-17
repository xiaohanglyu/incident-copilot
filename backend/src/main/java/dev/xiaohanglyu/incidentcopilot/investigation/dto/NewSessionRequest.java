package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.util.Set;

import tools.jackson.databind.JsonNode;

/**
 * New Chat: an empty session with this model.
 *
 * @param title the trimmed title, or null for the default title
 */
public record NewSessionRequest(String modelId, String title) {

    private static final Set<String> FIELDS = Set.of("modelId", "title");

    public static NewSessionRequest from(JsonNode body) {
        MessageInput.requireOnly(body, FIELDS);
        String title = body.has("title") ? MessageInput.requireTitle(body, "title") : null;
        return new NewSessionRequest(MessageInput.requireText(body, "modelId").strip(), title);
    }
}
