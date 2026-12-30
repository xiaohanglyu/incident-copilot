package dev.xiaohanglyu.incidentcopilot.knowledge.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentContent;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentDraftView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/**
 * The working copies of documents that are not deleted, at most one per document.
 */
@Repository
public class DocumentDraftRepository {

    private final JdbcClient jdbcClient;

    DocumentDraftRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<DocumentDraftView> find(UUID projectId, UUID documentId) {
        return jdbcClient.sql("""
                SELECT draft.*, creator.display_name AS creator_name, updater.display_name AS updater_name
                FROM document_draft draft
                JOIN document d ON d.id = draft.document_id
                JOIN app_user creator ON creator.id = draft.created_by
                JOIN app_user updater ON updater.id = draft.updated_by
                WHERE draft.project_id = :projectId AND draft.document_id = :documentId AND d.deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("documentId", documentId)
                .query(DocumentDraftRepository::draftOf)
                .optional();
    }

    /**
     * What a new draft of a published document starts from: the current version's content, at
     * the revision the first save must name. Nothing is stored until that save.
     */
    public Optional<DocumentDraftView> findStartingPoint(UUID projectId, UUID documentId) {
        return jdbcClient.sql("""
                SELECT version.document_id, version.title, version.description, version.document_type, version.tags,
                       version.body, version.draft_revision AS revision, version.published_by AS created_by,
                       version.published_by AS updated_by, version.published_at AS created_at,
                       version.published_at AS updated_at, publisher.display_name AS creator_name,
                       publisher.display_name AS updater_name
                FROM document d
                JOIN document_version version ON version.id = d.current_version_id
                JOIN app_user publisher ON publisher.id = version.published_by
                WHERE d.project_id = :projectId AND d.id = :documentId AND d.deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("documentId", documentId)
                .query(DocumentDraftRepository::draftOf)
                .optional();
    }

    /**
     * Inserts a new document's draft at revision 1.
     */
    public void insert(UUID projectId, UUID documentId, DocumentContent content, UUID actorId) {
        insert(projectId, documentId, content, 1, actorId);
    }

    /**
     * Inserts a published document's draft at the revision after the one it started from.
     */
    public void insertAfter(UUID projectId, UUID documentId, long startingRevision, DocumentContent content,
            UUID actorId) {
        insert(projectId, documentId, content, startingRevision + 1, actorId);
    }

    private void insert(UUID projectId, UUID documentId, DocumentContent content, long revision, UUID actorId) {
        jdbcClient.sql("""
                INSERT INTO document_draft (document_id, project_id, title, description, document_type, tags, body,
                                            revision, created_by, updated_by, created_at, updated_at)
                VALUES (:documentId, :projectId, :title, :description, :type, :tags, :body, :revision, :actorId,
                        :actorId, now(), now())
                """)
                .param("documentId", documentId)
                .param("projectId", projectId)
                .params(contentParameters(content))
                .param("revision", revision)
                .param("actorId", actorId)
                .update();
    }

    /**
     * Replaces the content if the draft is still at this revision, raising it by one.
     */
    public boolean update(UUID projectId, UUID documentId, long expectedRevision, DocumentContent content,
            UUID actorId) {
        return jdbcClient.sql("""
                UPDATE document_draft
                SET title = :title, description = :description, document_type = :type, tags = :tags, body = :body,
                    updated_by = :actorId, updated_at = now(), revision = revision + 1
                WHERE project_id = :projectId AND document_id = :documentId AND revision = :revision
                """)
                .param("projectId", projectId)
                .param("documentId", documentId)
                .param("revision", expectedRevision)
                .params(contentParameters(content))
                .param("actorId", actorId)
                .update() == 1;
    }

    public void delete(UUID projectId, UUID documentId) {
        jdbcClient.sql("DELETE FROM document_draft WHERE project_id = :projectId AND document_id = :documentId")
                .param("projectId", projectId)
                .param("documentId", documentId)
                .update();
    }

    static Map<String, Object> contentParameters(DocumentContent content) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("title", content.title());
        parameters.put("description", content.description());
        parameters.put("type", content.type().name());
        parameters.put("tags", new SqlArrayValue("text", content.tags().toArray()));
        parameters.put("body", content.body());
        return parameters;
    }

    private static DocumentDraftView draftOf(ResultSet row, int rowNumber) throws SQLException {
        return new DocumentDraftView(row.getObject("document_id", UUID.class), row.getString("title"),
                row.getString("description"), DocumentType.valueOf(row.getString("document_type")),
                List.of((String[]) row.getArray("tags").getArray()), row.getString("body"), row.getLong("revision"),
                new UserReference(row.getObject("created_by", UUID.class), row.getString("creator_name")),
                new UserReference(row.getObject("updated_by", UUID.class), row.getString("updater_name")),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }
}
