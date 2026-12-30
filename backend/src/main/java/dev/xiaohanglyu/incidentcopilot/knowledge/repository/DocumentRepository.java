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
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentSource;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentStatus;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentSummary;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Documents that are not deleted, shown with their draft's content. Every query names the
 * project as well as the document, so a document is never found through another project.
 */
@Repository
public class DocumentRepository {

    private static final String LIVE_DOCUMENTS = """
             FROM document d
             JOIN document_draft draft ON draft.document_id = d.id
             WHERE d.project_id = :projectId AND d.deleted_at IS NULL
               AND (CAST(:knowledgeBaseId AS uuid) IS NULL OR d.knowledge_base_id = :knowledgeBaseId)
            """;

    private final JdbcClient jdbcClient;

    DocumentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<DocumentView> find(UUID projectId, UUID documentId) {
        return jdbcClient.sql("""
                SELECT d.id, d.project_id, d.knowledge_base_id, d.source, d.enabled, d.revision, d.created_by,
                       d.created_at, draft.title, draft.description, draft.document_type, draft.tags, draft.body,
                       draft.updated_by, draft.updated_at, creator.display_name AS creator_name,
                       updater.display_name AS updater_name
                FROM document d
                JOIN document_draft draft ON draft.document_id = d.id
                JOIN app_user creator ON creator.id = d.created_by
                JOIN app_user updater ON updater.id = draft.updated_by
                WHERE d.project_id = :projectId AND d.id = :id AND d.deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("id", documentId)
                .query(DocumentRepository::documentOf)
                .optional();
    }

    /** The project's documents, most recently changed first; one base's when it is not null. */
    public PageResponse<DocumentSummary> list(UUID projectId, UUID knowledgeBaseId, PageQuery page) {
        long total = jdbcClient.sql("SELECT count(*)" + LIVE_DOCUMENTS)
                .param("projectId", projectId)
                .param("knowledgeBaseId", knowledgeBaseId)
                .query(Long.class)
                .single();
        List<DocumentSummary> documents = jdbcClient.sql("""
                SELECT d.id, d.knowledge_base_id, d.source, d.enabled, draft.title, draft.description,
                       draft.document_type, draft.tags, draft.updated_at
                """ + LIVE_DOCUMENTS + " ORDER BY draft.updated_at DESC, d.id LIMIT :limit OFFSET :offset")
                .param("projectId", projectId)
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(DocumentRepository::summaryOf)
                .list();
        return PageResponse.of(documents, page, total);
    }

    /** Inserts an enabled document at revision 1 and returns its ID. Its draft is inserted separately. */
    public UUID insert(UUID projectId, UUID knowledgeBaseId, DocumentSource source, UUID actorId) {
        return jdbcClient.sql("""
                INSERT INTO document (project_id, knowledge_base_id, source, enabled, revision, created_by, updated_by,
                                      created_at, updated_at)
                VALUES (:projectId, :knowledgeBaseId, :source, true, 1, :actorId, :actorId, now(), now())
                RETURNING id
                """)
                .param("projectId", projectId)
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("source", source.name())
                .param("actorId", actorId)
                .query(UUID.class)
                .single();
    }

    /** Replaces the settings if the document is still at this revision, raising it by one. */
    public boolean update(UUID projectId, UUID documentId, long expectedRevision, UUID knowledgeBaseId,
            boolean enabled, UUID actorId) {
        return jdbcClient.sql("""
                UPDATE document
                SET knowledge_base_id = :knowledgeBaseId, enabled = :enabled, updated_by = :actorId,
                    updated_at = now(), revision = revision + 1
                WHERE project_id = :projectId AND id = :id AND revision = :revision AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("id", documentId)
                .param("revision", expectedRevision)
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("enabled", enabled)
                .param("actorId", actorId)
                .update() == 1;
    }

    public boolean markDeleted(UUID projectId, UUID documentId, UUID actorId) {
        return jdbcClient.sql("""
                UPDATE document
                SET deleted_at = now(), updated_by = :actorId, updated_at = now(), revision = revision + 1
                WHERE project_id = :projectId AND id = :id AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("id", documentId)
                .param("actorId", actorId)
                .update() == 1;
    }

    /** Marks every document in the base deleted. */
    public void markAllDeleted(UUID projectId, UUID knowledgeBaseId, UUID actorId) {
        jdbcClient.sql("""
                UPDATE document
                SET deleted_at = now(), updated_by = :actorId, updated_at = now(), revision = revision + 1
                WHERE project_id = :projectId AND knowledge_base_id = :knowledgeBaseId AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("actorId", actorId)
                .update();
    }

    private static DocumentView documentOf(ResultSet row, int rowNumber) throws SQLException {
        return new DocumentView(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
                row.getObject("knowledge_base_id", UUID.class), DocumentSource.valueOf(row.getString("source")),
                DocumentStatus.DRAFT, row.getBoolean("enabled"), row.getLong("revision"), row.getString("title"),
                row.getString("description"), DocumentType.valueOf(row.getString("document_type")),
                List.of((String[]) row.getArray("tags").getArray()), row.getString("body"),
                new UserReference(row.getObject("created_by", UUID.class), row.getString("creator_name")),
                new UserReference(row.getObject("updated_by", UUID.class), row.getString("updater_name")),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

    private static DocumentSummary summaryOf(ResultSet row, int rowNumber) throws SQLException {
        return new DocumentSummary(row.getObject("id", UUID.class), row.getObject("knowledge_base_id", UUID.class),
                row.getString("title"), row.getString("description"),
                DocumentType.valueOf(row.getString("document_type")),
                List.of((String[]) row.getArray("tags").getArray()), DocumentSource.valueOf(row.getString("source")),
                DocumentStatus.DRAFT, row.getBoolean("enabled"),
                row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }
}
