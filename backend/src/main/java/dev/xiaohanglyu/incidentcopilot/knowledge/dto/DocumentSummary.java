package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentSource;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentStatus;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;

/**
 * A document in a list, without its body. The update time is that of the content shown.
 *
 * @param versionNumber the current version's number, or null before the first publication
 * @param hasDraft whether a draft exists, or null for a reader who may not know
 */
public record DocumentSummary(UUID id, UUID knowledgeBaseId, String title, String description, DocumentType type,
        List<String> tags, DocumentSource source, DocumentStatus status, boolean enabled, Long versionNumber,
        Boolean hasDraft, Instant updatedAt) {
}
