package dev.xiaohanglyu.incidentcopilot.incident.repository;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentDetails;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;

/**
 * A stored incident, with the names of the users it refers to.
 */
public record IncidentRecord(UUID id, String incidentNumber, UUID projectId, IncidentDetails details,
        IncidentStatus status, UserReference createdBy, UserReference investigator, Instant createdAt,
        Instant updatedAt, long version) {
}
