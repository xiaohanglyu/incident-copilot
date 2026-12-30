package dev.xiaohanglyu.incidentcopilot.knowledge.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentSource;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentStatus;
import dev.xiaohanglyu.incidentcopilot.knowledge.domain.DocumentType;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentSummary;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.DocumentView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Documents that are not deleted, shown with their current version's content, or with their
 * draft's until they are published. Every query names the project as well as the document, so
 * a document is never found through another project.
 */
@Repository
public class DocumentRepository {

    // Without drafts, a document that was never published is not there at all.
    private static final String VISIBLE_DOCUMENTS = """
             FROM document d
             LEFT JOIN document_version version ON version.id = d.current_version_id
             LEFT JOIN document_draft draft ON draft.document_id = d.id AND :includesDrafts
             WHERE d.project_id = :projectId AND d.deleted_at IS NULL
               AND (version.id IS NOT NULL OR draft.document_id IS NOT NULL)
            """;

    private static final String VISIBLE_COLUMNS = """
             version.version_number,
             CASE WHEN :includesDrafts THEN draft.document_id IS NOT NULL END AS has_draft,
             COALESCE(version.title, draft.title) AS title,
             CASE WHEN version.id IS NULL THEN draft.description ELSE version.description END AS description,
             COALESCE(version.document_type, draft.document_type) AS document_type,
             COALESCE(version.tags, draft.tags) AS tags,
             COALESCE(version.published_at, draft.updated_at) AS content_updated_at
            """;

    private static final String DOCUMENTS_WITH_TITLE = """
            SELECT 1 FROM document d
            LEFT JOIN document_version version ON version.id = d.current_version_id
            LEFT JOIN document_draft draft ON draft.document_id = d.id
            WHERE d.knowledge_base_id = :knowledgeBaseId AND d.deleted_at IS NULL
              AND lower(:title) IN (lower(version.title), lower(draft.title))
            """;

    private static final String IN_KNOWLEDGE_BASE = """
             AND (CAST(:knowledgeBaseId AS uuid) IS NULL OR d.knowledge_base_id = :knowledgeBaseId)
            """;

    private final JdbcClient jdbcClient;

    DocumentRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The document as its managers see it.
     */
    public Optional<DocumentView> find(UUID projectId, UUID documentId) {
        return find(projectId, documentId, true);
    }

    /**
     * The document as readers see it, if it is published.
     */
    public Optional<DocumentView> findPublished(UUID projectId, UUID documentId) {
        return find(projectId, documentId, false);
    }

    /**
     * The project's documents, most recently changed first; one base's when it is not null.
     */
    public PageResponse<DocumentSummary> list(UUID projectId, UUID knowledgeBaseId, PageQuery page) {
        return list(projectId, knowledgeBaseId, page, true);
    }

    /**
     * The same list as readers see it: published documents, most recently published first.
     */
    public PageResponse<DocumentSummary> listPublished(UUID projectId, UUID knowledgeBaseId, PageQuery page) {
        return list(projectId, knowledgeBaseId, page, false);
    }

    private Optional<DocumentView> find(UUID projectId, UUID documentId, boolean includesDrafts) {
        return jdbcClient.sql("""
                SELECT visible.*, creator.display_name AS creator_name, updater.display_name AS updater_name
                FROM (SELECT d.id, d.project_id, d.knowledge_base_id, d.source, d.enabled, d.revision, d.created_by,
                             d.created_at, d.current_version_id, COALESCE(version.body, draft.body) AS body,
                             COALESCE(version.published_by, draft.updated_by) AS content_updated_by,
                """ + VISIBLE_COLUMNS + VISIBLE_DOCUMENTS + """
                       AND d.id = :id) visible
                JOIN app_user creator ON creator.id = visible.created_by
                JOIN app_user updater ON updater.id = visible.content_updated_by
                """)
                .param("projectId", projectId)
                .param("id", documentId)
                .param("includesDrafts", includesDrafts)
                .query(DocumentRepository::documentOf)
                .optional();
    }

    private PageResponse<DocumentSummary> list(UUID projectId, UUID knowledgeBaseId, PageQuery page,
            boolean includesDrafts) {
        long total = jdbcClient.sql("SELECT count(*)" + VISIBLE_DOCUMENTS + IN_KNOWLEDGE_BASE)
                .param("projectId", projectId)
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("includesDrafts", includesDrafts)
                .query(Long.class)
                .single();
        List<DocumentSummary> documents = jdbcClient.sql("""
                SELECT d.id, d.knowledge_base_id, d.source, d.enabled,
                """ + VISIBLE_COLUMNS + VISIBLE_DOCUMENTS + IN_KNOWLEDGE_BASE
                + " ORDER BY content_updated_at DESC, d.id LIMIT :limit OFFSET :offset")
                .param("projectId", projectId)
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("includesDrafts", includesDrafts)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(DocumentRepository::summaryOf)
                .list();
        return PageResponse.of(documents, page, total);
    }

    /**
     * Whether any document in the base uses the title, ignoring case, in its current version or draft.
     */
    public boolean isTitleTaken(UUID knowledgeBaseId, String title) {
        return jdbcClient.sql("SELECT EXISTS (" + DOCUMENTS_WITH_TITLE + ")")
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("title", title)
                .query(Boolean.class)
                .single();
    }

    /**
     * Whether a document other than this one uses the title in the base.
     */
    public boolean isTitleTakenByAnother(UUID knowledgeBaseId, String title, UUID documentId) {
        return jdbcClient.sql("SELECT EXISTS (" + DOCUMENTS_WITH_TITLE + " AND d.id <> :documentId)")
                .param("knowledgeBaseId", knowledgeBaseId)
                .param("title", title)
                .param("documentId", documentId)
                .query(Boolean.class)
                .single();
    }

    /**
     * Inserts an enabled document at revision 1 and returns its ID. Its draft is inserted separately.
     */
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

    /**
     * Replaces the settings if the document is still at this revision, raising it by one.
     */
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

    /**
     * Makes a version the one readers see, raising the document's revision by one.
     */
    public void changeCurrentVersion(UUID projectId, UUID documentId, UUID versionId, UUID actorId) {
        jdbcClient.sql("""
                UPDATE document
                SET current_version_id = :versionId, updated_by = :actorId, updated_at = now(), revision = revision + 1
                WHERE project_id = :projectId AND id = :id AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("id", documentId)
                .param("versionId", versionId)
                .param("actorId", actorId)
                .update();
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
                statusOf(row), row.getBoolean("enabled"), row.getLong("revision"),
                row.getObject("current_version_id", UUID.class), row.getObject("version_number", Long.class),
                row.getObject("has_draft", Boolean.class), row.getString("title"), row.getString("description"),
                DocumentType.valueOf(row.getString("document_type")),
                List.of((String[]) row.getArray("tags").getArray()), row.getString("body"),
                new UserReference(row.getObject("created_by", UUID.class), row.getString("creator_name")),
                new UserReference(row.getObject("content_updated_by", UUID.class), row.getString("updater_name")),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("content_updated_at", OffsetDateTime.class).toInstant());
    }

    private static DocumentSummary summaryOf(ResultSet row, int rowNumber) throws SQLException {
        return new DocumentSummary(row.getObject("id", UUID.class), row.getObject("knowledge_base_id", UUID.class),
                row.getString("title"), row.getString("description"),
                DocumentType.valueOf(row.getString("document_type")),
                List.of((String[]) row.getArray("tags").getArray()), DocumentSource.valueOf(row.getString("source")),
                statusOf(row), row.getBoolean("enabled"), row.getObject("version_number", Long.class),
                row.getObject("has_draft", Boolean.class),
                row.getObject("content_updated_at", OffsetDateTime.class).toInstant());
    }

    private static DocumentStatus statusOf(ResultSet row) throws SQLException {
        return row.getObject("version_number") == null ? DocumentStatus.DRAFT : DocumentStatus.PUBLISHED;
    }
}
