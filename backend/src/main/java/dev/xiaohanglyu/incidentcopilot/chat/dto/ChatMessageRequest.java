package dev.xiaohanglyu.incidentcopilot.chat.dto;

import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import tools.jackson.databind.JsonNode;

/**
 * A prompt for one model. Only {@code modelId} and {@code prompt} are accepted: a body
 * that tries to add history, instructions, tools, or provider settings is refused rather
 * than silently trimmed.
 *
 * @param prompt the text exactly as submitted, line breaks and surrounding spaces kept
 */
public record ChatMessageRequest(String modelId, String prompt) {

    private static final Set<String> FIELDS = Set.of("modelId", "prompt");

    public static ChatMessageRequest from(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalidRequest("The body must be a JSON object.");
        }

        for (String field : body.propertyNames()) {
            if (!FIELDS.contains(field)) {
                throw ApiException.invalidRequest("Unknown field: " + field + ".");
            }
        }

        return new ChatMessageRequest(requireText(body, "modelId"), requireText(body, "prompt"));
    }

    private static String requireText(JsonNode body, String field) {
        JsonNode value = body.get(field);

        if (value == null || !value.isString() || value.asString().isBlank()) {
            throw ApiException.invalidRequest(field + " is required.");
        }
        return value.asString();
    }
}
