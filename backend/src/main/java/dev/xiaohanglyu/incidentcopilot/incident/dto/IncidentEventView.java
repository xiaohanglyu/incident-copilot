package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentEventType;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;

/**
 * One timeline entry. The statuses are null for events that changed no status, and the
 * reason is null when none was given.
 *
 * @param createdAt the server's time of the change
 */
public record IncidentEventView(UUID id, long version, IncidentEventType eventType, UserReference actor,
        IncidentStatus previousStatus, IncidentStatus newStatus, String reason, Instant createdAt) {
}
