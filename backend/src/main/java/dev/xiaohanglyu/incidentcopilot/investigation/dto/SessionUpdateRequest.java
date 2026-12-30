package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import tools.jackson.databind.JsonNode;

/**
 * A rename or a model change, never both, against the session version the sender saw.
 *
 * @param title the trimmed new title, or null when the model changes
 * @param modelId the model for later turns, or null when the title changes
 */
public record SessionUpdateRequest(long version, String title, String modelId) {

    private static final Set<String> FIELDS = Set.of("version", "title", "modelId");

    public static SessionUpdateRequest from(JsonNode body) {
        MessageInput.requireOnly(body, FIELDS);
        long version = MessageInput.requireVersion(body, "version");

        if (body.has("title") == body.has("modelId")) {
            throw ApiException.invalidRequest("Give exactly one of title or modelId.");
        }

        if (body.has("title")) {
            return new SessionUpdateRequest(version, MessageInput.requireTitle(body, "title"), null);
        }
        return new SessionUpdateRequest(version, null, MessageInput.requireText(body, "modelId").strip());
    }
}
