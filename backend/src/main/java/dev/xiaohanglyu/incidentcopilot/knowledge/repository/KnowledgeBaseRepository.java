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
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseInput.NewKnowledgeBase;
import dev.xiaohanglyu.incidentcopilot.knowledge.dto.KnowledgeBaseView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Knowledge bases that are not deleted. Every query names the project as well as the
 * base, so a base is never found through another project.
 */
@Repository
public class KnowledgeBaseRepository {

    private static final String SELECT_KNOWLEDGE_BASE = """
            SELECT b.*, creator.display_name AS creator_name, updater.display_name AS updater_name,
                   (SELECT count(*) FROM document d
                    WHERE d.project_id = b.project_id AND d.knowledge_base_id = b.id
                      AND d.deleted_at IS NULL
                      AND (:countsDrafts OR d.current_version_id IS NOT NULL)) AS document_count
            FROM knowledge_base b
            JOIN app_user creator ON creator.id = b.created_by
            JOIN app_user updater ON updater.id = b.updated_by
            WHERE b.project_id = :projectId AND b.deleted_at IS NULL
            """;

    private final JdbcClient jdbcClient;

    KnowledgeBaseRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Locks the project until the transaction ends, so changes to its knowledge bases and
     * documents happen one at a time. Uniqueness checks, moves, and base deletions then
     * never race each other or a change of the project's status. References to the project
     * from other tables, such as a new incident, do not wait.
     *
     * @return false when the project does not exist
     */
    public boolean lockProject(UUID projectId) {
        return jdbcClient.sql("SELECT id FROM project WHERE id = :id FOR NO KEY UPDATE")
                .param("id", projectId)
                .query(UUID.class)
                .optional()
                .isPresent();
    }

    /**
     * The base, counting every document in it.
     */
    public Optional<KnowledgeBaseView> find(UUID projectId, UUID knowledgeBaseId) {
        return find(projectId, knowledgeBaseId, true);
    }

    /**
     * The base, counting only published documents, so a reader learns nothing about drafts.
     */
    public Optional<KnowledgeBaseView> findForReader(UUID projectId, UUID knowledgeBaseId) {
        return find(projectId, knowledgeBaseId, false);
    }

    private Optional<KnowledgeBaseView> find(UUID projectId, UUID knowledgeBaseId, boolean countsDrafts) {
        return jdbcClient.sql(SELECT_KNOWLEDGE_BASE + " AND b.id = :id")
                .param("projectId", projectId)
                .param("id", knowledgeBaseId)
                .param("countsDrafts", countsDrafts)
                .query(KnowledgeBaseRepository::knowledgeBaseOf)
                .optional();
    }

    /**
     * The project's bases by name, counting every document in them.
     */
    public PageResponse<KnowledgeBaseView> list(UUID projectId, PageQuery page) {
        return list(projectId, page, true);
    }

    /**
     * The project's bases by name, counting only published documents.
     */
    public PageResponse<KnowledgeBaseView> listForReader(UUID projectId, PageQuery page) {
        return list(projectId, page, false);
    }

    private PageResponse<KnowledgeBaseView> list(UUID projectId, PageQuery page, boolean countsDrafts) {
        long total = jdbcClient.sql("""
                SELECT count(*) FROM knowledge_base WHERE project_id = :projectId AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .query(Long.class)
                .single();
        List<KnowledgeBaseView> knowledgeBases = jdbcClient.sql(SELECT_KNOWLEDGE_BASE
                + " ORDER BY lower(b.name), b.id LIMIT :limit OFFSET :offset")
                .param("projectId", projectId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .param("countsDrafts", countsDrafts)
                .query(KnowledgeBaseRepository::knowledgeBaseOf)
                .list();
        return PageResponse.of(knowledgeBases, page, total);
    }

    /**
     * Whether any base in the project uses the name, ignoring case.
     */
    public boolean isNameTaken(UUID projectId, String name) {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM knowledge_base
                               WHERE project_id = :projectId AND lower(name) = lower(:name) AND deleted_at IS NULL)
                """)
                .param("projectId", projectId)
                .param("name", name)
                .query(Boolean.class)
                .single();
    }

    /**
     * Whether a base other than this one uses the name, ignoring case.
     */
    public boolean isNameTakenByAnother(UUID projectId, String name, UUID knowledgeBaseId) {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM knowledge_base
                               WHERE project_id = :projectId AND lower(name) = lower(:name) AND deleted_at IS NULL
                                 AND id <> :id)
                """)
                .param("projectId", projectId)
                .param("name", name)
                .param("id", knowledgeBaseId)
                .query(Boolean.class)
                .single();
    }

    /**
     * Inserts a base at revision 1 and returns it as readers see it.
     */
    public KnowledgeBaseView insert(UUID projectId, NewKnowledgeBase knowledgeBase, UUID actorId) {
        UUID knowledgeBaseId = jdbcClient.sql("""
                INSERT INTO knowledge_base (project_id, name, description, enabled, revision, created_by, updated_by,
                                            created_at, updated_at)
                VALUES (:projectId, :name, :description, :enabled, 1, :actorId, :actorId, now(), now())
                RETURNING id
                """)
                .param("projectId", projectId)
                .param("name", knowledgeBase.name())
                .param("description", knowledgeBase.description())
                .param("enabled", knowledgeBase.enabled())
                .param("actorId", actorId)
                .query(UUID.class)
                .single();

        return find(projectId, knowledgeBaseId).orElseThrow();
    }

    /**
     * Replaces the settings if the base is still at this revision, raising it by one.
     */
    public boolean update(UUID projectId, UUID knowledgeBaseId, long expectedRevision, String name,
            String description, boolean enabled, UUID actorId) {
        return jdbcClient.sql("""
                UPDATE knowledge_base
                SET name = :name, description = :description, enabled = :enabled, updated_by = :actorId,
                    updated_at = now(), revision = revision + 1
                WHERE project_id = :projectId AND id = :id AND revision = :revision AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("id", knowledgeBaseId)
                .param("revision", expectedRevision)
                .param("name", name)
                .param("description", description)
                .param("enabled", enabled)
                .param("actorId", actorId)
                .update() == 1;
    }

    /**
     * Marks the base deleted. Its documents are marked separately.
     */
    public boolean markDeleted(UUID projectId, UUID knowledgeBaseId, UUID actorId) {
        return jdbcClient.sql("""
                UPDATE knowledge_base
                SET deleted_at = now(), updated_by = :actorId, updated_at = now(), revision = revision + 1
                WHERE project_id = :projectId AND id = :id AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .param("id", knowledgeBaseId)
                .param("actorId", actorId)
                .update() == 1;
    }

    private static KnowledgeBaseView knowledgeBaseOf(ResultSet row, int rowNumber) throws SQLException {
        return new KnowledgeBaseView(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
                row.getString("name"), row.getString("description"), row.getBoolean("enabled"),
                row.getLong("document_count"), row.getLong("revision"),
                new UserReference(row.getObject("created_by", UUID.class), row.getString("creator_name")),
                new UserReference(row.getObject("updated_by", UUID.class), row.getString("updater_name")),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }
}
