package dev.xiaohanglyu.incidentcopilot.mcp.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.dto.UserReference;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpHeaderDefinition;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplate;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTemplateVersion;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTransport;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpTemplateInput;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * MCP templates and their versions. Every query leaves deleted templates out.
 */
@Repository
public class McpTemplateRepository {

    private static final String VERSION_COLUMNS = """
            v.version_number, v.description, v.transport, v.default_url, v.authentication_type, v.headers,
            v.created_by, author.display_name AS author_name, v.created_at AS version_created_at
            """;

    private static final String SELECT_TEMPLATE = "SELECT t.id, t.name, t.enabled, t.created_at, t.updated_at, "
            + VERSION_COLUMNS + """
            FROM mcp_template t
            JOIN LATERAL (
                SELECT * FROM mcp_template_version WHERE template_id = t.id ORDER BY version_number DESC LIMIT 1
            ) v ON TRUE
            LEFT JOIN app_user author ON author.id = v.created_by
            WHERE t.deleted_at IS NULL
            """;

    private final JdbcClient jdbcClient;
    private final JsonMapper jsonMapper;

    McpTemplateRepository(JdbcClient jdbcClient, JsonMapper jsonMapper) {
        this.jdbcClient = jdbcClient;
        this.jsonMapper = jsonMapper;
    }

    public Optional<McpTemplate> find(UUID templateId) {
        return jdbcClient.sql(SELECT_TEMPLATE + " AND t.id = :id")
                .param("id", templateId)
                .query(this::mapTemplate)
                .optional();
    }

    /**
     * Holds the template until the surrounding transaction ends, so its changes are taken
     * one at a time. Must run in a transaction. Does nothing if the template is missing.
     */
    public void lockForUpdate(UUID templateId) {
        jdbcClient.sql("SELECT id FROM mcp_template WHERE id = :id AND deleted_at IS NULL FOR UPDATE")
                .param("id", templateId)
                .query(UUID.class)
                .optional();
    }

    public PageResponse<McpTemplate> list(PageQuery page) {
        return list(page, false);
    }

    /**
     * The templates projects can choose from.
     */
    public PageResponse<McpTemplate> listEnabled(PageQuery page) {
        return list(page, true);
    }

    private PageResponse<McpTemplate> list(PageQuery page, boolean isEnabledOnly) {
        String enabledFilter = isEnabledOnly ? " AND t.enabled" : "";
        long total = jdbcClient.sql("SELECT count(*) FROM mcp_template t WHERE t.deleted_at IS NULL" + enabledFilter)
                .query(Long.class)
                .single();
        List<McpTemplate> templates = jdbcClient
                .sql(SELECT_TEMPLATE + enabledFilter + " ORDER BY lower(t.name), t.id LIMIT :limit OFFSET :offset")
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(this::mapTemplate)
                .list();
        return PageResponse.of(templates, page, total);
    }

    public PageResponse<McpTemplateVersion> listVersions(UUID templateId, PageQuery page) {
        long total = jdbcClient.sql("SELECT count(*) FROM mcp_template_version WHERE template_id = :templateId")
                .param("templateId", templateId)
                .query(Long.class)
                .single();
        List<McpTemplateVersion> versions = jdbcClient.sql("SELECT " + VERSION_COLUMNS + """
                FROM mcp_template_version v
                LEFT JOIN app_user author ON author.id = v.created_by
                WHERE v.template_id = :templateId
                ORDER BY v.version_number DESC LIMIT :limit OFFSET :offset
                """)
                .param("templateId", templateId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(this::mapVersion)
                .list();
        return PageResponse.of(versions, page, total);
    }

    /**
     * Inserts an enabled template without a version and returns its ID.
     */
    public UUID insert(String name) {
        return jdbcClient.sql("""
                INSERT INTO mcp_template (name, enabled, created_at, updated_at) VALUES (:name, TRUE, now(), now())
                RETURNING id
                """)
                .param("name", name)
                .query(UUID.class)
                .single();
    }

    public void appendVersion(UUID templateId, long versionNumber, McpTemplateInput input, UUID actorId) {
        jdbcClient.sql("""
                INSERT INTO mcp_template_version (template_id, version_number, description, transport, default_url,
                                                  authentication_type, headers, created_by, created_at)
                VALUES (:templateId, :versionNumber, :description, :transport, :defaultUrl, :authenticationType,
                        CAST(:headers AS jsonb), :actorId, now())
                """)
                .param("templateId", templateId)
                .param("versionNumber", versionNumber)
                .param("description", input.description())
                .param("transport", McpTransport.STREAMABLE_HTTP.name())
                .param("defaultUrl", input.defaultUrl())
                .param("authenticationType", input.authenticationType().name())
                .param("headers", jsonMapper.writeValueAsString(input.headers()))
                .param("actorId", actorId)
                .update();
    }

    public void updateName(UUID templateId, String name) {
        jdbcClient.sql("UPDATE mcp_template SET name = :name, updated_at = now() WHERE id = :id")
                .param("id", templateId)
                .param("name", name)
                .update();
    }

    public void updateEnabled(UUID templateId, boolean enabled) {
        jdbcClient.sql("UPDATE mcp_template SET enabled = :enabled, updated_at = now() WHERE id = :id")
                .param("id", templateId)
                .param("enabled", enabled)
                .update();
    }

    /**
     * Records the deletion. The versions stay for whatever is pinned to them.
     */
    public void softDelete(UUID templateId) {
        jdbcClient.sql("UPDATE mcp_template SET deleted_at = now(), updated_at = now() WHERE id = :id")
                .param("id", templateId)
                .update();
    }

    private McpTemplate mapTemplate(ResultSet row, int rowNumber) throws SQLException {
        return new McpTemplate(row.getObject("id", UUID.class), row.getString("name"), row.getBoolean("enabled"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant(), mapVersion(row, rowNumber));
    }

    private McpTemplateVersion mapVersion(ResultSet row, int rowNumber) throws SQLException {
        UUID authorId = row.getObject("created_by", UUID.class);
        UserReference author = authorId == null ? null : new UserReference(authorId, row.getString("author_name"));
        return new McpTemplateVersion(row.getLong("version_number"), row.getString("description"),
                McpTransport.valueOf(row.getString("transport")), row.getString("default_url"),
                McpAuthenticationType.valueOf(row.getString("authentication_type")),
                List.of(jsonMapper.readValue(row.getString("headers"), McpHeaderDefinition[].class)), author,
                row.getObject("version_created_at", OffsetDateTime.class).toInstant());
    }
}
