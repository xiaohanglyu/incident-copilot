package dev.xiaohanglyu.incidentcopilot.incident.repository;

import java.sql.Array;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentDetails;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.domain.Severity;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentFilter;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentSummary;
import org.springframework.jdbc.core.support.AbstractSqlTypeValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Incidents. Every query names the project as well as the incident, so an incident is
 * never found through another project. Changes match the expected version and raise it
 * by one in the same statement; zero rows updated means someone else changed it first.
 */
@Repository
public class IncidentRepository {

    private static final String SELECT_INCIDENT = """
            SELECT i.*, creator.display_name AS creator_name, investigator.display_name AS investigator_name
            FROM incident i
            JOIN app_user creator ON creator.id = i.created_by
            JOIN app_user investigator ON investigator.id = i.investigator_id
            """;

    private final JdbcClient jdbcClient;

    IncidentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * A new UUID v7 from PostgreSQL, for the incident about to be inserted.
     */
    public UUID generateId() {
        return jdbcClient.sql("SELECT uuidv7()").query(UUID.class).single();
    }

    /**
     * Inserts an OPEN incident at version 1, with the actor as creator and investigator.
     *
     * @return false, inserting nothing, when the incident number is already taken
     */
    public boolean insert(UUID id, String incidentNumber, UUID projectId, IncidentDetails details, UUID actorId) {
        return jdbcClient.sql("""
                INSERT INTO incident (id, incident_number, project_id, title, description, severity, status,
                                      affected_services, symptoms, occurred_at, additional_context, created_by,
                                      investigator_id, created_at, updated_at, version)
                VALUES (:id, :incidentNumber, :projectId, :title, :description, :severity, 'OPEN',
                        :affectedServices, :symptoms, :occurredAt, :additionalContext, :actorId,
                        :actorId, now(), now(), 1)
                ON CONFLICT (incident_number) DO NOTHING
                """)
                .param("id", id)
                .param("incidentNumber", incidentNumber)
                .param("projectId", projectId)
                .params(detailParameters(details))
                .param("actorId", actorId)
                .update() == 1;
    }

    public Optional<IncidentRecord> find(UUID projectId, UUID incidentId) {
        return jdbcClient.sql(SELECT_INCIDENT + " WHERE i.project_id = :projectId AND i.id = :id")
                .param("projectId", projectId)
                .param("id", incidentId)
                .query(IncidentRepository::incidentOf)
                .optional();
    }

    /**
     * Finds the incident and locks its row until the transaction ends, so changes that
     * depend on its status and version, such as admitting a message, happen one at a time.
     */
    public Optional<IncidentRecord> lockForUpdate(UUID projectId, UUID incidentId) {
        return jdbcClient.sql(SELECT_INCIDENT + " WHERE i.project_id = :projectId AND i.id = :id FOR UPDATE OF i")
                .param("projectId", projectId)
                .param("id", incidentId)
                .query(IncidentRepository::incidentOf)
                .optional();
    }

    /**
     * Replaces the details if the incident is still at this version and still editable.
     */
    public boolean updateDetails(UUID projectId, UUID incidentId, long expectedVersion, IncidentDetails details) {
        return jdbcClient.sql("""
                UPDATE incident
                SET title = :title, description = :description, severity = :severity,
                    affected_services = :affectedServices, symptoms = :symptoms, occurred_at = :occurredAt,
                    additional_context = :additionalContext, updated_at = now(), version = version + 1
                WHERE project_id = :projectId AND id = :id AND version = :version
                  AND status IN ('OPEN', 'INVESTIGATING')
                """)
                .param("projectId", projectId)
                .param("id", incidentId)
                .param("version", expectedVersion)
                .params(detailParameters(details))
                .update() == 1;
    }

    /**
     * Moves the incident on if it is still at this version and in this status.
     */
    public boolean updateStatus(UUID projectId, UUID incidentId, long expectedVersion, IncidentStatus from,
            IncidentStatus to) {
        return jdbcClient.sql("""
                UPDATE incident SET status = :to, updated_at = now(), version = version + 1
                WHERE project_id = :projectId AND id = :id AND version = :version AND status = :from
                """)
                .param("projectId", projectId)
                .param("id", incidentId)
                .param("version", expectedVersion)
                .param("from", from.name())
                .param("to", to.name())
                .update() == 1;
    }

    /**
     * The project's incidents that match the filter, newest first, with the matching total.
     */
    public PageResponse<IncidentSummary> list(UUID projectId, IncidentFilter filter, PageQuery page) {
        StringBuilder where = new StringBuilder(" WHERE i.project_id = :projectId");
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("projectId", projectId);

        if (filter.query() != null) {
            where.append(" AND (i.incident_number = :number OR i.title ILIKE :titlePattern ESCAPE '\\')");
            parameters.put("number", filter.queryAsNumber());
            parameters.put("titlePattern", "%" + likeEscaped(filter.query()) + "%");
        }

        if (filter.status() != null) {
            where.append(" AND i.status = :status");
            parameters.put("status", filter.status().name());
        }

        if (filter.severity() != null) {
            where.append(" AND i.severity = :severity");
            parameters.put("severity", filter.severity().name());
        }

        if (filter.investigatorId() != null) {
            where.append(" AND i.investigator_id = :investigatorId");
            parameters.put("investigatorId", filter.investigatorId());
        }

        long total = jdbcClient.sql("SELECT count(*) FROM incident i" + where)
                .params(parameters)
                .query(Long.class)
                .single();
        List<IncidentSummary> incidents = jdbcClient.sql(SELECT_INCIDENT + where
                + " ORDER BY i.created_at DESC, i.id LIMIT :limit OFFSET :offset")
                .params(parameters)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query((row, rowNumber) -> summaryOf(incidentOf(row, rowNumber)))
                .list();
        return PageResponse.of(incidents, page, total);
    }

    private static Map<String, Object> detailParameters(IncidentDetails details) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("title", details.title());
        parameters.put("description", details.description());
        parameters.put("severity", details.severity().name());
        parameters.put("affectedServices", textArray(details.affectedServices()));
        parameters.put("symptoms", details.symptoms());
        parameters.put("occurredAt", details.occurredAt() == null ? null
                : OffsetDateTime.ofInstant(details.occurredAt(), ZoneOffset.UTC));
        parameters.put("additionalContext", details.additionalContext());
        return parameters;
    }

    // A PostgreSQL text[]; passing a Java array would expand it into a value list.
    private static AbstractSqlTypeValue textArray(List<String> values) {
        return new AbstractSqlTypeValue() {
            @Override
            protected Object createTypeValue(Connection connection, int sqlType, String typeName)
                    throws SQLException {
                return connection.createArrayOf("text", values.toArray());
            }
        };
    }

    // Escapes LIKE wildcards, so the query matches its own characters.
    private static String likeEscaped(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static IncidentSummary summaryOf(IncidentRecord incident) {
        return new IncidentSummary(incident.id(), incident.incidentNumber(), incident.details().title(),
                incident.details().severity(), incident.status(), incident.investigator(), incident.createdAt(),
                incident.updatedAt());
    }

    private static IncidentRecord incidentOf(ResultSet row, int rowNumber) throws SQLException {
        IncidentDetails details = new IncidentDetails(row.getString("title"), row.getString("description"),
                Severity.valueOf(row.getString("severity")), services(row.getArray("affected_services")),
                row.getString("symptoms"), instant(row, "occurred_at"), row.getString("additional_context"));
        UserReference creator = new UserReference(row.getObject("created_by", UUID.class),
                row.getString("creator_name"));
        UserReference investigator = new UserReference(row.getObject("investigator_id", UUID.class),
                row.getString("investigator_name"));
        return new IncidentRecord(row.getObject("id", UUID.class), row.getString("incident_number"),
                row.getObject("project_id", UUID.class), details, IncidentStatus.valueOf(row.getString("status")),
                creator, investigator, instant(row, "created_at"), instant(row, "updated_at"), row.getLong("version"));
    }

    private static List<String> services(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }

    static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
