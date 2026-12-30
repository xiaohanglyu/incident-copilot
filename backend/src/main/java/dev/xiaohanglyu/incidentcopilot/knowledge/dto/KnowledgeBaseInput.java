package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.util.Set;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import tools.jackson.databind.JsonNode;

/**
 * Reads knowledge base request bodies, and the fields documents share with them. A body
 * may name only the fields its request accepts; any other is a 400.
 */
public final class KnowledgeBaseInput {

    static final int MAX_NAME_LENGTH = 100;
    static final int MAX_DESCRIPTION_LENGTH = 2_000;

    static final String DESCRIPTION = "description";
    static final String ENABLED = "enabled";
    static final String REVISION = "revision";
    private static final String NAME = "name";

    private static final Set<String> NEW_FIELDS = Set.of(NAME, DESCRIPTION, ENABLED);
    private static final Set<String> SETTINGS_FIELDS = Set.of(REVISION, NAME, DESCRIPTION, ENABLED);

    private KnowledgeBaseInput() {
    }

    /**
     * A validated new knowledge base. The description is null when none was given.
     */
    public record NewKnowledgeBase(String name, String description, boolean enabled) {
    }

    /**
     * A validated settings change. An omitted name or enabled flag is null. The description
     * can be cleared, so whether it was supplied is kept separately.
     */
    public record SettingsChange(long expectedRevision, String name, boolean hasDescription, String description,
            Boolean enabled) {
    }

    /**
     * A new base: the name required, AI Retrieval on unless the body turns it off.
     */
    public static NewKnowledgeBase newKnowledgeBase(JsonNode body) {
        requireOnly(body, NEW_FIELDS);

        return new NewKnowledgeBase(requireText(body, NAME, MAX_NAME_LENGTH), optionalDescription(body),
                !body.has(ENABLED) || requireBoolean(body, ENABLED));
    }

    /**
     * A settings change: the expected revision and at least one setting.
     */
    public static SettingsChange settingsChange(JsonNode body) {
        requireOnly(body, SETTINGS_FIELDS);

        long revision = requireRevision(body);

        if (body.size() == 1) {
            throw ApiException.invalidRequest("Send at least one setting to change.");
        }
        return new SettingsChange(revision, body.has(NAME) ? requireText(body, NAME, MAX_NAME_LENGTH) : null,
                body.has(DESCRIPTION), optionalDescription(body),
                body.has(ENABLED) ? requireBoolean(body, ENABLED) : null);
    }

    static void requireOnly(JsonNode body, Set<String> accepted) {
        if (body == null || !body.isObject()) {
            throw ApiException.invalidRequest("The body must be a JSON object.");
        }
        for (String field : body.propertyNames()) {
            if (!accepted.contains(field)) {
                throw ApiException.invalidRequest(field + " cannot be set in this request.");
            }
        }
    }

    /**
     * Trimmed, nonblank text of at most this many characters.
     */
    static String requireText(JsonNode body, String field, int maxLength) {
        JsonNode value = body.get(field);

        if (value == null || !value.isString() || value.stringValue().isBlank()) {
            throw ApiException.invalidRequest(field + " is required.");
        }
        return requireStorable(value.stringValue().strip(), field, maxLength);
    }

    /**
     * The description, trimmed. Absent, null, and blank all mean none.
     */
    static String optionalDescription(JsonNode body) {
        JsonNode value = body.get(DESCRIPTION);

        if (value == null || value.isNull()) {
            return null;
        }

        if (!value.isString()) {
            throw ApiException.invalidRequest("description must be a string or null.");
        }
        String description = value.stringValue().strip();
        return description.isEmpty() ? null : requireStorable(description, DESCRIPTION, MAX_DESCRIPTION_LENGTH);
    }

    static boolean requireBoolean(JsonNode body, String field) {
        JsonNode value = body.get(field);

        if (!value.isBoolean()) {
            throw ApiException.invalidRequest(field + " must be true or false.");
        }
        return value.booleanValue();
    }

    static long requireRevision(JsonNode body) {
        JsonNode value = body.get(REVISION);

        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
            throw ApiException.invalidRequest("revision must be a positive whole number.");
        }
        return value.longValue();
    }

    /**
     * Text PostgreSQL can hold: within the limit and without the NUL character.
     */
    static String requireStorable(String text, String field, int maxLength) {
        if (text.length() > maxLength) {
            throw ApiException.invalidRequest(field + " must be at most " + maxLength + " characters.");
        }

        if (text.indexOf('\0') >= 0) {
            throw ApiException.invalidRequest(field + " contains a character that cannot be saved.");
        }
        return text;
    }
}
