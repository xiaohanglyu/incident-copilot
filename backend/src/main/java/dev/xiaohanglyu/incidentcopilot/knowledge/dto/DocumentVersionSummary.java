package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;

/**
 * A publication in a document's version history, without its body.
 */
public record DocumentVersionSummary(UUID id, long versionNumber, String title, DocumentType type,
        UserReference publishedBy, Instant publishedAt) {
}
