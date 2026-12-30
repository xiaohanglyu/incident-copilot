package dev.xiaohanglyu.incidentcopilot.knowledge.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.incident.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentContent;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentVersionSummary;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentVersionView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Publications, which are never changed or removed. Versions of a deleted document stay
 * here, so callers check first that the document may be read.
 */
@Repository
public class DocumentVersionRepository {

    private final JdbcClient jdbcClient;

    DocumentVersionRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<DocumentVersionView> find(UUID projectId, UUID documentId, UUID versionId) {
        return jdbcClient.sql("""
                SELECT version.*, publisher.display_name AS publisher_name
                FROM document_version version
                JOIN app_user publisher ON publisher.id = version.published_by
                WHERE version.project_id = :projectId AND version.document_id = :documentId AND version.id = :id
                """)
                .param("projectId", projectId)
                .param("documentId", documentId)
                .param("id", versionId)
                .query(DocumentVersionRepository::versionOf)
                .optional();
    }

    /** The document's versions, newest first. */
    public PageResponse<DocumentVersionSummary> list(UUID projectId, UUID documentId, PageQuery page) {
        long total = jdbcClient.sql("""
                SELECT count(*) FROM document_version WHERE project_id = :projectId AND document_id = :documentId
                """)
                .param("projectId", projectId)
                .param("documentId", documentId)
                .query(Long.class)
                .single();
        List<DocumentVersionSummary> versions = jdbcClient.sql("""
                SELECT version.id, version.version_number, version.title, version.document_type, version.published_by,
                       version.published_at, publisher.display_name AS publisher_name
                FROM document_version version
                JOIN app_user publisher ON publisher.id = version.published_by
                WHERE version.project_id = :projectId AND version.document_id = :documentId
                ORDER BY version.version_number DESC LIMIT :limit OFFSET :offset
                """)
                .param("projectId", projectId)
                .param("documentId", documentId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(DocumentVersionRepository::summaryOf)
                .list();
        return PageResponse.of(versions, page, total);
    }

    /**
     * Adds the document's next version, numbered from 1. The caller holds the project's lock,
     * so two publications never compute the same number.
     *
     * @param draftRevision the revision the document's next draft starts from
     */
    public DocumentVersionView insert(UUID projectId, UUID documentId, DocumentContent content, long draftRevision,
            UUID actorId) {
        UUID versionId = jdbcClient.sql("""
                INSERT INTO document_version (project_id, document_id, version_number, title, description,
                                              document_type, tags, body, draft_revision, published_by, published_at)
                SELECT :projectId, :documentId, COALESCE(max(version_number), 0) + 1, :title, :description, :type,
                       :tags, :body, :draftRevision, :actorId, now()
                FROM document_version WHERE document_id = :documentId
                RETURNING id
                """)
                .param("projectId", projectId)
                .param("documentId", documentId)
                .params(DocumentDraftRepository.contentParameters(content))
                .param("draftRevision", draftRevision)
                .param("actorId", actorId)
                .query(UUID.class)
                .single();

        return find(projectId, documentId, versionId).orElseThrow();
    }

    private static DocumentVersionView versionOf(ResultSet row, int rowNumber) throws SQLException {
        return new DocumentVersionView(row.getObject("id", UUID.class), row.getObject("document_id", UUID.class),
                row.getLong("version_number"), row.getString("title"), row.getString("description"),
                DocumentType.valueOf(row.getString("document_type")),
                List.of((String[]) row.getArray("tags").getArray()), row.getString("body"), publisherOf(row),
                row.getObject("published_at", OffsetDateTime.class).toInstant());
    }

    private static DocumentVersionSummary summaryOf(ResultSet row, int rowNumber) throws SQLException {
        return new DocumentVersionSummary(row.getObject("id", UUID.class), row.getLong("version_number"),
                row.getString("title"), DocumentType.valueOf(row.getString("document_type")), publisherOf(row),
                row.getObject("published_at", OffsetDateTime.class).toInstant());
    }

    private static UserReference publisherOf(ResultSet row) throws SQLException {
        return new UserReference(row.getObject("published_by", UUID.class), row.getString("publisher_name"));
    }
}
