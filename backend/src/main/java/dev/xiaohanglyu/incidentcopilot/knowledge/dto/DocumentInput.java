package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentContent;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import tools.jackson.databind.JsonNode;

import static dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.DESCRIPTION;
import static dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.ENABLED;
import static dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.REVISION;

/**
 * Reads document request bodies and the list's knowledge base filter.
 */
public final class DocumentInput {

    static final int MAX_TITLE_LENGTH = 200;
    static final int MAX_BODY_LENGTH = 200_000;
    static final int MAX_TAGS = 20;
    static final int MAX_TAG_LENGTH = 50;

    public static final String KNOWLEDGE_BASE_ID = "knowledgeBaseId";
    private static final String TITLE = "title";
    private static final String TYPE = "type";
    private static final String TAGS = "tags";
    private static final String BODY = "body";

    private static final Set<String> NEW_FIELDS = Set.of(KNOWLEDGE_BASE_ID, TITLE, DESCRIPTION, TYPE, TAGS, BODY);
    private static final Set<String> DRAFT_FIELDS = Set.of(REVISION, TITLE, DESCRIPTION, TYPE, TAGS, BODY);
    private static final Set<String> REVISION_FIELDS = Set.of(REVISION);
    private static final Set<String> SETTINGS_FIELDS = Set.of(REVISION, KNOWLEDGE_BASE_ID, ENABLED);

    private DocumentInput() {
    }

    public record NewDocument(UUID knowledgeBaseId, DocumentContent content) {
    }

    /**
     * A validated draft save, which replaces the whole working copy.
     */
    public record DraftChange(long expectedRevision, DocumentContent content) {
    }

    /**
     * A validated settings change. An omitted setting is null.
     */
    public record SettingsChange(long expectedRevision, UUID knowledgeBaseId, Boolean enabled) {
    }

    /**
     * A new document. The type is General unless the body names one.
     */
    public static NewDocument newDocument(JsonNode body) {
        KnowledgeBaseInput.requireOnly(body, NEW_FIELDS);

        DocumentType type = body.has(TYPE) ? requireType(body) : DocumentType.GENERAL;
        return new NewDocument(requireKnowledgeBaseId(body), contentOf(body, type));
    }

    /**
     * A draft save. It replaces everything, so it must name the type.
     */
    public static DraftChange draftChange(JsonNode body) {
        KnowledgeBaseInput.requireOnly(body, DRAFT_FIELDS);

        return new DraftChange(KnowledgeBaseInput.requireRevision(body), contentOf(body, requireType(body)));
    }

    /**
     * A settings change: the expected revision, and a move, the AI Retrieval flag, or both.
     */
    public static SettingsChange settingsChange(JsonNode body) {
        KnowledgeBaseInput.requireOnly(body, SETTINGS_FIELDS);

        long revision = KnowledgeBaseInput.requireRevision(body);

        if (body.size() == 1) {
            throw ApiException.invalidRequest("Send at least one setting to change.");
        }
        return new SettingsChange(revision, body.has(KNOWLEDGE_BASE_ID) ? requireKnowledgeBaseId(body) : null,
                body.has(ENABLED) ? KnowledgeBaseInput.requireBoolean(body, ENABLED) : null);
    }

    /**
     * The revision a publication or rollback expects: the draft's or the document's.
     */
    public static long expectedRevision(JsonNode body) {
        KnowledgeBaseInput.requireOnly(body, REVISION_FIELDS);

        return KnowledgeBaseInput.requireRevision(body);
    }

    /**
     * The base to list, or null for every base in the project.
     */
    public static UUID knowledgeBaseFilter(String value) {
        return value == null ? null : parseKnowledgeBaseId(value);
    }

    private static DocumentContent contentOf(JsonNode body, DocumentType type) {
        return new DocumentContent(KnowledgeBaseInput.requireText(body, TITLE, MAX_TITLE_LENGTH),
                KnowledgeBaseInput.optionalDescription(body), type, tags(body.get(TAGS)), requireBody(body));
    }

    // The Markdown exactly as written. It may be empty but not absent, so a save never clears it by omission.
    private static String requireBody(JsonNode body) {
        JsonNode value = body.get(BODY);

        if (value == null || !value.isString()) {
            throw ApiException.invalidRequest("body must be a string.");
        }
        return KnowledgeBaseInput.requireStorable(value.stringValue(), BODY, MAX_BODY_LENGTH);
    }

    private static DocumentType requireType(JsonNode body) {
        JsonNode value = body.get(TYPE);

        if (value != null && value.isString()) {
            for (DocumentType type : DocumentType.values()) {
                if (type.name().equals(value.stringValue())) {
                    return type;
                }
            }
        }
        throw ApiException.invalidRequest("type must be a document type, such as RUNBOOK or GENERAL.");
    }

    // Distinct, trimmed tags in the order given. Absent or null means none.
    private static List<String> tags(JsonNode value) {
        if (value == null || value.isNull()) {
            return List.of();
        }

        if (!value.isArray()) {
            throw ApiException.invalidRequest("tags must be an array of strings.");
        }
        Set<String> tags = new LinkedHashSet<>();
        for (JsonNode element : value) {
            if (!element.isString() || element.stringValue().isBlank()) {
                throw ApiException.invalidRequest("tags must contain only nonblank strings.");
            }
            tags.add(KnowledgeBaseInput.requireStorable(element.stringValue().strip(), "Each tag", MAX_TAG_LENGTH));
        }

        if (tags.size() > MAX_TAGS) {
            throw ApiException.invalidRequest("A document can have at most " + MAX_TAGS + " tags.");
        }
        return List.copyOf(tags);
    }

    private static UUID requireKnowledgeBaseId(JsonNode body) {
        JsonNode value = body.get(KNOWLEDGE_BASE_ID);
        return parseKnowledgeBaseId(value != null && value.isString() ? value.stringValue() : "");
    }

    private static UUID parseKnowledgeBaseId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw ApiException.invalidRequest("knowledgeBaseId must be a UUID.");
        }
    }
}
