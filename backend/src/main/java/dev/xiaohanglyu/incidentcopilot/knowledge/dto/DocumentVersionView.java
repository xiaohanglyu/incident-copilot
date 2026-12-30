package dev.xiaohanglyu.incidentcopilot.knowledge.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;

/**
 * One publication of a document, exactly as it was published.
 */
public record DocumentVersionView(UUID id, UUID documentId, long versionNumber, String title, String description,
        DocumentType type, List<String> tags, String body, UserReference publishedBy, Instant publishedAt) {
}
