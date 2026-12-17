package dev.xiaohanglyu.incidentcopilot.investigation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationSession;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Investigation sessions. Every query names the incident as well as the session, so a
 * session is never found through another incident.
 */
@Repository
public class InvestigationSessionRepository {

    /** The title every default session gets. */
    public static final String DEFAULT_TITLE = "Investigation";

    private static final String SELECT_SESSION = """
            SELECT s.*, creator.display_name AS creator_name
            FROM investigation_session s
            JOIN app_user creator ON creator.id = s.created_by
            """;

    private final JdbcClient jdbcClient;

    InvestigationSessionRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<InvestigationSession> findDefault(UUID incidentId) {
        return jdbcClient.sql(SELECT_SESSION + " WHERE s.incident_id = :incidentId AND s.is_default")
                .param("incidentId", incidentId)
                .query(InvestigationSessionRepository::sessionOf)
                .optional();
    }

    public Optional<InvestigationSession> find(UUID incidentId, UUID sessionId) {
        return jdbcClient.sql(SELECT_SESSION + " WHERE s.incident_id = :incidentId AND s.id = :id")
                .param("incidentId", incidentId)
                .param("id", sessionId)
                .query(InvestigationSessionRepository::sessionOf)
                .optional();
    }

    /** Inserts the incident's default session at version 1 and returns its ID. */
    public UUID insertDefault(UUID incidentId, String modelId, UUID actorId) {
        return jdbcClient.sql("""
                INSERT INTO investigation_session (incident_id, is_default, title, model_id, created_by, created_at,
                                                   updated_at, version)
                VALUES (:incidentId, true, :title, :modelId, :actorId, now(), now(), 1)
                RETURNING id
                """)
                .param("incidentId", incidentId)
                .param("title", DEFAULT_TITLE)
                .param("modelId", modelId)
                .param("actorId", actorId)
                .query(UUID.class)
                .single();
    }

    /** Raises the version by one for an admitted message, if the session is still at this version. */
    public boolean recordMessageAdmitted(UUID sessionId, long expectedVersion) {
        return jdbcClient.sql("""
                UPDATE investigation_session SET updated_at = now(), version = version + 1
                WHERE id = :id AND version = :version
                """)
                .param("id", sessionId)
                .param("version", expectedVersion)
                .update() == 1;
    }

    private static InvestigationSession sessionOf(ResultSet row, int rowNumber) throws SQLException {
        UserReference creator = new UserReference(row.getObject("created_by", UUID.class),
                row.getString("creator_name"));
        return new InvestigationSession(row.getObject("id", UUID.class), row.getObject("incident_id", UUID.class),
                row.getBoolean("is_default"), row.getString("title"), row.getString("model_id"), creator,
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant(), row.getLong("version"));
    }
}
