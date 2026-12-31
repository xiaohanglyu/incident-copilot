package dev.xiaohanglyu.incidentcopilot.mcp.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpAuthenticationType;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnection;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpConnectionHeader;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpHeaderDefinition;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpPinnedTemplate;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpServerSettings;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestFailureReason;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestOutcome;
import dev.xiaohanglyu.incidentcopilot.mcp.domain.McpTestResult;
import dev.xiaohanglyu.incidentcopilot.mcp.dto.McpConnectionInput;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * MCP connections that are not deleted. Reads name the project as well as the connection,
 * so a connection is never found through another project. A connection is read whatever
 * happened to its template.
 */
@Repository
public class McpConnectionRepository {

    private static final String SELECT_CONNECTION = """
            SELECT c.*, t.id AS template_id, t.name AS template_name, pinned.version_number, pinned.authentication_type,
                   pinned.headers AS template_headers, available.version_number AS available_version_number
            FROM mcp_connection c
            JOIN mcp_template_version pinned ON pinned.id = c.template_version_id
            JOIN mcp_template t ON t.id = pinned.template_id
            LEFT JOIN LATERAL (
                SELECT max(v.version_number) AS version_number FROM mcp_template_version v
                WHERE v.template_id = t.id AND v.version_number > pinned.version_number
                  AND t.enabled AND t.deleted_at IS NULL
            ) available ON TRUE
            WHERE c.project_id = :projectId AND c.deleted_at IS NULL
            """;

    private static final String SELECT_VERSION_ID = """
            (SELECT id FROM mcp_template_version WHERE template_id = :templateId AND version_number = :versionNumber)
            """;

    private final JdbcClient jdbcClient;
    private final JsonMapper jsonMapper;

    McpConnectionRepository(JdbcClient jdbcClient, JsonMapper jsonMapper) {
        this.jdbcClient = jdbcClient;
        this.jsonMapper = jsonMapper;
    }

    public Optional<McpConnection> find(UUID projectId, UUID connectionId) {
        return jdbcClient.sql(SELECT_CONNECTION + " AND c.id = :id")
                .param("projectId", projectId)
                .param("id", connectionId)
                .query(this::mapConnection)
                .optional();
    }

    public PageResponse<McpConnection> list(UUID projectId, PageQuery page) {
        long total = jdbcClient.sql("""
                SELECT count(*) FROM mcp_connection WHERE project_id = :projectId AND deleted_at IS NULL
                """)
                .param("projectId", projectId)
                .query(Long.class)
                .single();
        List<McpConnection> connections = jdbcClient
                .sql(SELECT_CONNECTION + " ORDER BY lower(c.name), c.id LIMIT :limit OFFSET :offset")
                .param("projectId", projectId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(this::mapConnection)
                .list();
        return PageResponse.of(connections, page, total);
    }

    /**
     * Holds the connection until the surrounding transaction ends, so its changes are taken
     * one at a time. Must run in a transaction. Does nothing if the connection is missing.
     */
    public void lockForUpdate(UUID projectId, UUID connectionId) {
        jdbcClient.sql("""
                SELECT id FROM mcp_connection
                WHERE project_id = :projectId AND id = :id AND deleted_at IS NULL FOR UPDATE
                """)
                .param("projectId", projectId)
                .param("id", connectionId)
                .query(UUID.class)
                .optional();
    }

    /**
     * Inserts a disabled, untested connection and returns its ID.
     */
    public UUID insert(UUID projectId, UUID templateId, long versionNumber, McpConnectionInput input,
            McpServerSettings settings, byte[] encryptedCredentials, UUID actorId) {
        return jdbcClient.sql("""
                INSERT INTO mcp_connection (project_id, template_version_id, name, description, url,
                                            api_key_header_name, headers, encrypted_credentials,
                                            configuration_revision, enabled, test_result, version, created_by,
                                            updated_by, created_at, updated_at)
                VALUES (:projectId, %s, :name, :description, :url, :apiKeyHeaderName, CAST(:headers AS jsonb),
                        :encryptedCredentials, 1, FALSE, 'UNTESTED', 1, :actorId, :actorId, now(), now())
                RETURNING id
                """.formatted(SELECT_VERSION_ID))
                .param("projectId", projectId)
                .param("templateId", templateId)
                .param("versionNumber", versionNumber)
                .param("name", input.name())
                .param("description", input.description())
                .param("url", settings.url())
                .param("apiKeyHeaderName", settings.apiKeyHeaderName())
                .param("headers", jsonMapper.writeValueAsString(settings.headers()))
                .param("encryptedCredentials", encryptedCredentials)
                .param("actorId", actorId)
                .query(UUID.class)
                .single();
    }

    /**
     * Saves the name and description if the connection is still at this version. The test and
     * enabled state stay.
     */
    public boolean updateDetails(UUID connectionId, long expectedVersion, String name, String description,
            UUID actorId) {
        return jdbcClient.sql("""
                UPDATE mcp_connection
                SET name = :name, description = :description, version = version + 1, updated_by = :actorId,
                    updated_at = now()
                WHERE id = :id AND version = :version
                """)
                .param("id", connectionId)
                .param("version", expectedVersion)
                .param("name", name)
                .param("description", description)
                .param("actorId", actorId)
                .update() == 1;
    }

    /**
     * Replaces the server settings, which disables the connection and forgets its test.
     */
    public void replaceSettings(UUID connectionId, McpServerSettings settings, byte[] encryptedCredentials) {
        jdbcClient.sql("""
                UPDATE mcp_connection
                SET url = :url, api_key_header_name = :apiKeyHeaderName, headers = CAST(:headers AS jsonb),
                    encrypted_credentials = :encryptedCredentials, configuration_revision = configuration_revision + 1,
                    enabled = FALSE, tested_revision = NULL, test_result = 'UNTESTED', test_failure_reason = NULL,
                    tested_at = NULL
                WHERE id = :id
                """)
                .param("id", connectionId)
                .param("url", settings.url())
                .param("apiKeyHeaderName", settings.apiKeyHeaderName())
                .param("headers", jsonMapper.writeValueAsString(settings.headers()))
                .param("encryptedCredentials", encryptedCredentials)
                .update();
    }

    /**
     * Moves the connection to another template version with settings that just passed their
     * test. The enabled state stays.
     */
    public void upgrade(UUID connectionId, UUID templateId, long versionNumber, McpServerSettings settings,
            byte[] encryptedCredentials, UUID actorId) {
        jdbcClient.sql("""
                UPDATE mcp_connection
                SET template_version_id = %s, url = :url, api_key_header_name = :apiKeyHeaderName,
                    headers = CAST(:headers AS jsonb), encrypted_credentials = :encryptedCredentials,
                    configuration_revision = configuration_revision + 1, tested_revision = configuration_revision + 1,
                    test_result = 'SUCCESS', test_failure_reason = NULL, tested_at = now(), version = version + 1,
                    updated_by = :actorId, updated_at = now()
                WHERE id = :id
                """.formatted(SELECT_VERSION_ID))
                .param("id", connectionId)
                .param("templateId", templateId)
                .param("versionNumber", versionNumber)
                .param("url", settings.url())
                .param("apiKeyHeaderName", settings.apiKeyHeaderName())
                .param("headers", jsonMapper.writeValueAsString(settings.headers()))
                .param("encryptedCredentials", encryptedCredentials)
                .param("actorId", actorId)
                .update();
    }

    public void updateEnabled(UUID connectionId, boolean enabled, UUID actorId) {
        jdbcClient.sql("""
                UPDATE mcp_connection SET enabled = :enabled, updated_by = :actorId, updated_at = now() WHERE id = :id
                """)
                .param("id", connectionId)
                .param("enabled", enabled)
                .param("actorId", actorId)
                .update();
    }

    /**
     * Records a test result if the connection still has the configuration that was tested and
     * no test that started later has been recorded.
     */
    public boolean recordTest(UUID connectionId, long testedRevision, Instant startedAt, McpTestOutcome outcome) {
        return jdbcClient.sql("""
                UPDATE mcp_connection
                SET tested_revision = :testedRevision, test_result = :testResult,
                    test_failure_reason = :testFailureReason, tested_at = :startedAt
                WHERE id = :id AND configuration_revision = :testedRevision AND deleted_at IS NULL
                  AND (tested_at IS NULL OR tested_at <= :startedAt)
                """)
                .param("id", connectionId)
                .param("testedRevision", testedRevision)
                .param("startedAt", startedAt.atOffset(ZoneOffset.UTC))
                .param("testResult", outcome.result().name())
                .param("testFailureReason", outcome.isSuccessful() ? null : outcome.failureReason().name())
                .update() == 1;
    }

    /**
     * Records the deletion, disables the connection, and removes its credentials and secret headers.
     */
    public void softDelete(UUID connectionId, UUID actorId) {
        jdbcClient.sql("""
                UPDATE mcp_connection
                SET deleted_at = now(), enabled = FALSE, encrypted_credentials = NULL,
                    headers = jsonb_path_query_array(headers, '$[*] ? (@.isSecret == false)'),
                    version = version + 1, updated_by = :actorId, updated_at = now()
                WHERE id = :id
                """)
                .param("id", connectionId)
                .param("actorId", actorId)
                .update();
    }

    private McpConnection mapConnection(ResultSet row, int rowNumber) throws SQLException {
        McpPinnedTemplate template = new McpPinnedTemplate(row.getObject("template_id", UUID.class),
                row.getString("template_name"), row.getLong("version_number"),
                McpAuthenticationType.valueOf(row.getString("authentication_type")),
                List.of(jsonMapper.readValue(row.getString("template_headers"), McpHeaderDefinition[].class)));
        String failureReason = row.getString("test_failure_reason");

        return new McpConnection(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class), template,
                row.getObject("available_version_number", Long.class), row.getString("name"),
                row.getString("description"), row.getString("url"), row.getString("api_key_header_name"),
                List.of(jsonMapper.readValue(row.getString("headers"), McpConnectionHeader[].class)),
                row.getBytes("encrypted_credentials"), row.getLong("configuration_revision"),
                row.getBoolean("enabled"), row.getObject("tested_revision", Long.class),
                McpTestResult.valueOf(row.getString("test_result")),
                failureReason == null ? null : McpTestFailureReason.valueOf(failureReason),
                readInstant(row, "tested_at"), row.getLong("version"), readInstant(row, "created_at"),
                readInstant(row, "updated_at"));
    }

    private static Instant readInstant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
