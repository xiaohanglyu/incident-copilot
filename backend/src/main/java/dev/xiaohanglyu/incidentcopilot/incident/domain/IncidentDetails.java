package dev.xiaohanglyu.incidentcopilot.incident.domain;

import java.time.Instant;
import java.util.List;

/**
 * What the reporter told us: the details authorized users may correct while the incident
 * is open or under investigation. The service and the time may be unknown.
 *
 * @param affectedServices free-text service names, possibly none
 * @param occurredAt when it started, or null when unknown
 */
public record IncidentDetails(String title, String description, Severity severity, List<String> affectedServices,
        String symptoms, Instant occurredAt, String additionalContext) {

    public IncidentDetails {
        affectedServices = List.copyOf(affectedServices);
    }
}
