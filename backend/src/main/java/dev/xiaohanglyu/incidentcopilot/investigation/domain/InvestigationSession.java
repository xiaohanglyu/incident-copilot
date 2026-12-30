package dev.xiaohanglyu.incidentcopilot.investigation.domain;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;


/**
 * A stored investigation session: one conversation with a model about one incident.
 */
public record InvestigationSession(UUID id, UUID incidentId, boolean isDefault, String title, String modelId,
        UserReference createdBy, Instant createdAt, Instant updatedAt, long version) {
}
