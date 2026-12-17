package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import tools.jackson.databind.JsonNode;

/**
 * Reads the bodies of the two send requests. A body may name only the fields its request
 * accepts, so one that tries to add history, instructions, or provider settings is a 400
 * rather than silently trimmed.
 */
final class MessageInput {

    private MessageInput() {
    }

    static void requireOnly(JsonNode body, Set<String> fields) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalidRequest("The body must be a JSON object.");
        }
        for (String field : body.propertyNames()) {
            if (!fields.contains(field)) {
                throw ApiException.invalidRequest("Unknown field: " + field + ".");
            }
        }
    }

    /** The text exactly as submitted, which must not be blank. */
    static String requireText(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || !value.isString() || value.asString().isBlank()) {
            throw ApiException.invalidRequest(field + " is required.");
        }
        return value.asString();
    }

    static long requireVersion(JsonNode body, String field) {
        JsonNode value = body.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 1) {
            throw ApiException.invalidRequest(field + " must be a positive whole number.");
        }
        return value.asLong();
    }
}
