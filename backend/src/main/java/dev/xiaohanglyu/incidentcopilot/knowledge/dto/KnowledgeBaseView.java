package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;

/**
 * A knowledge base.
 *
 * @param enabled whether AI Retrieval is on
 * @param documentCount the documents a deletion would take with it
 */
public record KnowledgeBaseView(UUID id, UUID projectId, String name, String description, boolean enabled,
        long documentCount, long revision, UserReference createdBy, UserReference updatedBy, Instant createdAt,
        Instant updatedAt) {
}
