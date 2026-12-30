package dev.xiaohanglyu.incidentcopilot.incident.dto;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;

/**
 * Search and filters for the incident list, combined with AND. Each is null when not set.
 *
 * @param query matches the exact incident number, in any letter case, or part of the title
 */
public record IncidentFilter(String query, IncidentStatus status, Severity severity, UUID investigatorId) {

    public static final Set<String> PARAMETERS = Set.of("query", "status", "severity", "investigatorId");

    static final int MAX_QUERY_LENGTH = 200;

    public static IncidentFilter from(Map<String, String> parameters) {
        return new IncidentFilter(query(parameters.get("query")), status(parameters.get("status")),
                severity(parameters.get("severity")), investigatorId(parameters.get("investigatorId")));
    }

    /**
     * The query as an incident number would be written, for the exact-number match.
     */
    public String queryAsNumber() {
        return query == null ? null : query.toUpperCase(Locale.ROOT);
    }

    private static String query(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String query = value.strip();

        if (query.length() > MAX_QUERY_LENGTH) {
            throw ApiException.invalidRequest("query must be at most " + MAX_QUERY_LENGTH + " characters.");
        }
        return query;
    }

    private static IncidentStatus status(String value) {
        if (value == null) {
            return null;
        }
        for (IncidentStatus status : IncidentStatus.values()) {
            if (status.name().equals(value)) {
                return status;
            }
        }
        throw ApiException.invalidRequest("status must be OPEN, INVESTIGATING, RESOLVED, CLOSED, or CANCELLED.");
    }

    private static Severity severity(String value) {
        if (value == null) {
            return null;
        }
        for (Severity severity : Severity.values()) {
            if (severity.name().equals(value)) {
                return severity;
            }
        }
        throw ApiException.invalidRequest("severity must be SEV1, SEV2, SEV3, or SEV4.");
    }

    private static UUID investigatorId(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw ApiException.invalidRequest("investigatorId must be a user ID.");
        }
    }
}
