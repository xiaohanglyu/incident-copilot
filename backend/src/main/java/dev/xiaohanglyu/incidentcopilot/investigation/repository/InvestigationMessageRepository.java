package dev.xiaohanglyu.incidentcopilot.investigation.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.InvestigationMessage;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageRole;
import dev.xiaohanglyu.incidentcopilot.investigation.domain.MessageStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Investigation messages. A reply changes only while it is pending: every write to one
 * matches {@code status = 'PENDING'}, so a late write to a finished reply changes nothing.
 */
@Repository
public class InvestigationMessageRepository {

    private final JdbcClient jdbcClient;

    InvestigationMessageRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** One page of the session's messages, newest first. */
    public PageResponse<InvestigationMessage> listPage(UUID sessionId, PageQuery page) {
        long total = jdbcClient.sql("SELECT count(*) FROM investigation_message WHERE session_id = :sessionId")
                .param("sessionId", sessionId)
                .query(Long.class)
                .single();
        List<InvestigationMessage> messages = jdbcClient.sql("""
                SELECT * FROM investigation_message WHERE session_id = :sessionId
                ORDER BY sequence DESC LIMIT :limit OFFSET :offset
                """)
                .param("sessionId", sessionId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(InvestigationMessageRepository::messageOf)
                .list();
        return PageResponse.of(messages, page, total);
    }

    /** Every message of the session, oldest first. */
    public List<InvestigationMessage> listAll(UUID sessionId) {
        return jdbcClient.sql("SELECT * FROM investigation_message WHERE session_id = :sessionId ORDER BY sequence")
                .param("sessionId", sessionId)
                .query(InvestigationMessageRepository::messageOf)
                .list();
    }

    public Optional<InvestigationMessage> find(UUID messageId) {
        return jdbcClient.sql("SELECT * FROM investigation_message WHERE id = :id")
                .param("id", messageId)
                .query(InvestigationMessageRepository::messageOf)
                .optional();
    }

    public boolean hasPendingReply(UUID sessionId) {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM investigation_message WHERE session_id = :sessionId AND status = 'PENDING')
                """)
                .param("sessionId", sessionId)
                .query(Boolean.class)
                .single();
    }

    /**
     * Appends the user's complete message and the model's pending reply as the next two
     * messages of the session.
     *
     * @return the pending reply's ID
     */
    public UUID insertPair(UUID sessionId, String prompt, String modelId) {
        long next = jdbcClient.sql("""
                SELECT coalesce(max(sequence), 0) + 1 FROM investigation_message WHERE session_id = :sessionId
                """)
                .param("sessionId", sessionId)
                .query(Long.class)
                .single();

        insert(sessionId, next, MessageRole.USER, prompt, MessageStatus.COMPLETE, null);
        return insert(sessionId, next + 1, MessageRole.ASSISTANT, "", MessageStatus.PENDING, modelId);
    }

    /**
     * Ends a pending reply with this status and text.
     *
     * @return false, changing nothing, when the reply had already ended
     */
    public boolean finishReply(UUID messageId, MessageStatus status, String content) {
        return jdbcClient.sql("""
                UPDATE investigation_message SET status = :status, content = :content, updated_at = now()
                WHERE id = :id AND status = 'PENDING'
                """)
                .param("id", messageId)
                .param("status", status.name())
                .param("content", content)
                .update() == 1;
    }

    /**
     * Saves the text a streamed reply has so far, keeping it pending.
     *
     * @return false, changing nothing, when the reply had already ended
     */
    public boolean checkpointReply(UUID messageId, String content) {
        return jdbcClient.sql("""
                UPDATE investigation_message SET content = :content, updated_at = now()
                WHERE id = :id AND status = 'PENDING'
                """)
                .param("id", messageId)
                .param("content", content)
                .update() == 1;
    }

    /**
     * Fails the session's pending reply if it was admitted longer ago than the deadline,
     * so a reply abandoned by a crash or restart no longer blocks the next message.
     *
     * @return how many replies were expired: 0 or 1
     */
    public int expireAbandonedReplies(UUID sessionId, Duration deadline) {
        return jdbcClient.sql("""
                UPDATE investigation_message SET status = 'FAILED', updated_at = now()
                WHERE session_id = :sessionId AND status = 'PENDING'
                  AND created_at < now() - make_interval(secs => :seconds)
                """)
                .param("sessionId", sessionId)
                .param("seconds", deadline.toMillis() / 1000.0)
                .update();
    }

    private UUID insert(UUID sessionId, long sequence, MessageRole role, String content, MessageStatus status,
            String modelId) {
        return jdbcClient.sql("""
                INSERT INTO investigation_message (session_id, sequence, role, content, status, model_id, created_at,
                                                   updated_at)
                VALUES (:sessionId, :sequence, :role, :content, :status, :modelId, now(), now())
                RETURNING id
                """)
                .param("sessionId", sessionId)
                .param("sequence", sequence)
                .param("role", role.name())
                .param("content", content)
                .param("status", status.name())
                .param("modelId", modelId)
                .query(UUID.class)
                .single();
    }

    private static InvestigationMessage messageOf(ResultSet row, int rowNumber) throws SQLException {
        return new InvestigationMessage(row.getObject("id", UUID.class), row.getObject("session_id", UUID.class),
                row.getLong("sequence"), MessageRole.valueOf(row.getString("role")), row.getString("content"),
                MessageStatus.valueOf(row.getString("status")), row.getString("model_id"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }
}
