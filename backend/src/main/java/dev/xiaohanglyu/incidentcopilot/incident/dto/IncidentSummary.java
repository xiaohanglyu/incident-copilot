package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.time.Instant;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;

/** An incident as the list shows it. */
public record IncidentSummary(UUID id, String incidentNumber, String title, Severity severity, IncidentStatus status,
        UserReference investigator, Instant createdAt, Instant updatedAt) {
}
