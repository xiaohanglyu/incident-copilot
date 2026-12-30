package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentSource;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentStatus;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;

/**
 * A document with the content its reader may see: the current version once there is one,
 * and until then the draft, which only document managers get.
 *
 * @param enabled whether AI Retrieval is on for this document
 * @param revision the revision of the document's settings; its draft has its own
 * @param currentVersionId the current version, or null before the first publication
 * @param versionNumber the current version's number, or null before the first publication
 * @param hasDraft whether a draft exists, or null for a reader who may not know
 * @param updatedBy who last changed the content shown
 * @param updatedAt when the content shown was last changed
 */
public record DocumentView(UUID id, UUID projectId, UUID knowledgeBaseId, DocumentSource source,
        DocumentStatus status, boolean enabled, long revision, UUID currentVersionId, Long versionNumber,
        Boolean hasDraft, String title, String description, DocumentType type, List<String> tags, String body,
        UserReference createdBy, UserReference updatedBy, Instant createdAt, Instant updatedAt) {
}
