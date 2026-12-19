package dev.xiaohanglyu.incidentcopilot.incident.repository;

import java.util.List;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentEventType;
import dev.xiaohanglyu.incidentcopilot.incident.domain.IncidentStatus;
import dev.xiaohanglyu.incidentcopilot.incident.dto.IncidentEventView;
import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * An incident's history: one immutable event per incident version, timed by the
 * database. The table refuses updates and deletes.
 */
@Repository
public class IncidentEventRepository {

    private final JdbcClient jdbcClient;

    IncidentEventRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public void append(UUID incidentId, long version, IncidentEventType eventType, UUID actorId,
            IncidentStatus previousStatus, IncidentStatus newStatus, String reason) {
        jdbcClient.sql("""
                INSERT INTO incident_event (incident_id, version, event_type, actor_id, previous_status, new_status,
                                            reason, created_at)
                VALUES (:incidentId, :version, :eventType, :actorId, :previousStatus, :newStatus, :reason, now())
                """)
                .param("incidentId", incidentId)
                .param("version", version)
                .param("eventType", eventType.name())
                .param("actorId", actorId)
                .param("previousStatus", previousStatus == null ? null : previousStatus.name())
                .param("newStatus", newStatus == null ? null : newStatus.name())
                .param("reason", reason)
                .update();
    }

    /** The incident's events in version order, oldest first. */
    public PageResponse<IncidentEventView> list(UUID incidentId, PageQuery page) {
        long total = jdbcClient.sql("SELECT count(*) FROM incident_event WHERE incident_id = :incidentId")
                .param("incidentId", incidentId)
                .query(Long.class)
                .single();
        List<IncidentEventView> events = jdbcClient.sql("""
                SELECT e.*, actor.display_name AS actor_name
                FROM incident_event e JOIN app_user actor ON actor.id = e.actor_id
                WHERE e.incident_id = :incidentId
                ORDER BY e.version
                LIMIT :limit OFFSET :offset
                """)
                .param("incidentId", incidentId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query((row, rowNumber) -> new IncidentEventView(row.getObject("id", UUID.class),
                        row.getLong("version"), IncidentEventType.valueOf(row.getString("event_type")),
                        new UserReference(row.getObject("actor_id", UUID.class), row.getString("actor_name")),
                        statusOf(row.getString("previous_status")), statusOf(row.getString("new_status")),
                        row.getString("reason"), IncidentRepository.instant(row, "created_at")))
                .list();
        return PageResponse.of(events, page, total);
    }

    private static IncidentStatus statusOf(String value) {
        return value == null ? null : IncidentStatus.valueOf(value);
    }
}
