package dev.xiaohanglyu.incidentcopilot.investigation.dto;

import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import tools.jackson.databind.JsonNode;

/**
 * Reads the bodies of the send and session requests. A body may name only the fields its request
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

    /**
     * The text exactly as submitted, which must not be blank.
     */
    static String requireText(JsonNode body, String field) {
        JsonNode value = body.get(field);

        if (value == null || !value.isString() || value.asString().isBlank()) {
            throw ApiException.invalidRequest(field + " is required.");
        }
        return value.asString();
    }

    /**
     * The longest a session title may be, after trimming.
     */
    static final int MAX_TITLE_LENGTH = 120;

    /**
     * A one-line session title, trimmed, which must not be blank or too long.
     */
    static String requireTitle(JsonNode body, String field) {
        String title = requireText(body, field).strip();

        if (title.length() > MAX_TITLE_LENGTH) {
            throw ApiException.invalidRequest(field + " must be at most " + MAX_TITLE_LENGTH + " characters.");
        }

        if (title.contains("\n") || title.contains("\r")) {
            throw ApiException.invalidRequest(field + " must be one line.");
        }
        return title;
    }

    static long requireVersion(JsonNode body, String field) {
        JsonNode value = body.get(field);

        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 1) {
            throw ApiException.invalidRequest(field + " must be a positive whole number.");
        }
        return value.asLong();
    }
}
