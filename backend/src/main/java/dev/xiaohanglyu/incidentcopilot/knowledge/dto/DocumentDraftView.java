package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;

/**
 * A document's working copy, with the revision the next save must name.
 */
public record DocumentDraftView(UUID documentId, String title, String description, DocumentType type,
        List<String> tags, String body, long revision, UserReference createdBy, UserReference updatedBy,
        Instant createdAt, Instant updatedAt) {
}
