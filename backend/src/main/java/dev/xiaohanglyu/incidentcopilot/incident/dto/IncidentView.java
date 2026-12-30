package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;

/**
 * One incident with its reported details, for a reader allowed to see them.
 *
 * @param version the value to send back with the next change
 * @param actions what the current user may do now, so the header offers only that
 */
public record IncidentView(UUID id, String incidentNumber, UUID projectId, String title, String description,
        Severity severity, IncidentStatus status, List<String> affectedServices, String symptoms,
        Instant occurredAt, String additionalContext, UserReference createdBy, UserReference investigator,
        Instant createdAt, Instant updatedAt, long version, IncidentActions actions) {
}
