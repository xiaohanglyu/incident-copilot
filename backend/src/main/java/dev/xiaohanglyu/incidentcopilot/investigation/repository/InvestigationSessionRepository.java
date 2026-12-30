package dev.xiaohanglyu.incidentcopilot.investigation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationSession;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Investigation sessions. Every query names the incident as well as the session, so a
 * session is never found through another incident.
 */
@Repository
public class InvestigationSessionRepository {

    /**
     * The title the default session gets from the first Send.
     */
    public static final String DEFAULT_TITLE = "Investigation";

    /**
     * The title New Chat gives a session when none is chosen.
     */
    public static final String NEW_CHAT_TITLE = "New Chat";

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

    /**
     * A page of the incident's sessions, newest first; sessions created together by ID.
     */
    public PageResponse<InvestigationSession> listPage(UUID incidentId, PageQuery page) {
        long total = jdbcClient.sql("SELECT count(*) FROM investigation_session WHERE incident_id = :incidentId")
                .param("incidentId", incidentId)
                .query(Long.class)
                .single();
        List<InvestigationSession> sessions = jdbcClient.sql(SELECT_SESSION + """
                 WHERE s.incident_id = :incidentId
                ORDER BY s.created_at DESC, s.id ASC LIMIT :limit OFFSET :offset
                """)
                .param("incidentId", incidentId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(InvestigationSessionRepository::sessionOf)
                .list();
        return PageResponse.of(sessions, page, total);
    }

    /**
     * Inserts a session at version 1 and returns its ID.
     */
    public UUID insert(UUID incidentId, boolean isDefault, String title, String modelId, UUID actorId) {
        return jdbcClient.sql("""
                INSERT INTO investigation_session (incident_id, is_default, title, model_id, created_by, created_at,
                                                   updated_at, version)
                VALUES (:incidentId, :isDefault, :title, :modelId, :actorId, now(), now(), 1)
                RETURNING id
                """)
                .param("incidentId", incidentId)
                .param("isDefault", isDefault)
                .param("title", title)
                .param("modelId", modelId)
                .param("actorId", actorId)
                .query(UUID.class)
                .single();
    }

    /**
     * Renames the session if it is still at this version, raising the version by one.
     */
    public boolean updateTitle(UUID sessionId, long expectedVersion, String title) {
        return jdbcClient.sql("""
                UPDATE investigation_session SET title = :title, updated_at = now(), version = version + 1
                WHERE id = :id AND version = :version
                """)
                .param("id", sessionId)
                .param("version", expectedVersion)
                .param("title", title)
                .update() == 1;
    }

    /**
     * Changes the model for later turns if the session is still at this version, raising the version by one.
     */
    public boolean updateModel(UUID sessionId, long expectedVersion, String modelId) {
        return jdbcClient.sql("""
                UPDATE investigation_session SET model_id = :modelId, updated_at = now(), version = version + 1
                WHERE id = :id AND version = :version
                """)
                .param("id", sessionId)
                .param("version", expectedVersion)
                .param("modelId", modelId)
                .update() == 1;
    }

    /**
     * Raises the version by one for an admitted message, if the session is still at this version.
     */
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
