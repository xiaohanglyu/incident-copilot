package dev.xiaohanglyu.incidentcopilot.common.database;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Covers what startup does to the schema: an empty database is migrated, an already
 * migrated one is left alone, and a migration that fails or no longer matches its
 * recorded checksum stops the application rather than being applied over. Upgrading a
 * PostgreSQL 17.2 database is covered by {@link PostgresUpgradeIT}.
 *
 * <p>The container belongs to this test, so it runs with Docker Compose stopped.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class DatabaseMigrationIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = PostgresImages.current();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Test
    void recordsTheBaselineMigrationAsAppliedDuringStartup() {
        List<Map<String, Object>> history = jdbcTemplate
                .queryForList("SELECT version, success FROM flyway_schema_history ORDER BY installed_rank");

        assertThat(history).isNotEmpty();
        assertThat(history).allSatisfy(entry -> assertThat(entry.get("success")).isEqualTo(true));
        assertThat(history.getFirst().get("version")).isEqualTo("1");
    }

    @Test
    void appliesEveryMigrationToAFreshDatabase() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);

        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13",
                "14");
        assertThat(jdbcTemplate.queryForObject("SHOW server_version", String.class)).startsWith("18.7");
    }

    @Test
    void namesEveryApplicationTableAndItsConstraintsAndIndexesInTheSingular() {
        List<String> tables = jdbcTemplate.queryForList("""
                SELECT table_name FROM information_schema.tables
                WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                ORDER BY table_name
                """, String.class);
        List<String> constraintsAndIndexes = jdbcTemplate.queryForList("""
                SELECT conname FROM pg_constraint
                WHERE connamespace = 'public'::regnamespace AND conrelid <> 'flyway_schema_history'::regclass
                UNION ALL
                SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
                """, String.class);

        assertThat(tables).containsExactly("app_user", "document", "document_draft", "document_version", "incident",
                "incident_event", "investigation_message", "investigation_session", "knowledge_base", "mcp_connection",
                "mcp_template", "mcp_template_version", "project", "project_user_role", "role", "system_initialization",
                "tool_execution", "user_role");
        assertThat(constraintsAndIndexes).isNotEmpty().allSatisfy(name -> assertThat(tables)
                .anySatisfy(table -> assertThat(name).startsWith(table + "_")));
        assertThat(constraintsAndIndexes).contains("app_user_pkey", "app_user_issuer_subject_key",
                "project_user_role_role_code_role_scope_fkey", "user_role_role_scope_check",
                "system_initialization_pkey", "project_user_role_user_id_idx", "incident_incident_number_key",
                "incident_event_incident_id_version_key", "incident_project_id_created_at_idx");
    }

    @Test
    void keepsEveryOriginalTableWhenARenameCollides() {
        String url = freshDatabase("rename_collision_test");
        DataSource dataSource = dataSourceFor(url);
        Flyway.configure().dataSource(dataSource).target("4").load().migrate();
        JdbcTemplate database = new JdbcTemplate(dataSource);
        // The last table V5 renames, so the renames before it must be rolled back.
        database.execute("CREATE TABLE system_initialization (taken BOOLEAN)");

        startupWith(url).run(startup -> assertThat(startup).hasFailed());

        for (String table : List.of("users", "projects", "roles", "user_roles", "project_user_roles",
                "system_initializations")) {
            assertThat(database.queryForObject("SELECT count(*) FROM " + table, Long.class)).as(table).isNotNull();
        }
        assertThat(database.queryForList("SELECT version FROM flyway_schema_history ORDER BY installed_rank",
                String.class)).containsExactly("1", "2", "3", "4");
        assertThat(database.queryForObject("SELECT count(*) FROM roles", Long.class)).isEqualTo(4);
    }

    @Test
    void generatesUuidV7KeysForEveryEntityTable() {
        UUID userId = jdbcTemplate.queryForObject("""
                INSERT INTO app_user (issuer, subject, created_at, updated_at, last_login_at)
                VALUES ('https://idp.example.com', ?, now(), now(), now())
                RETURNING id
                """, UUID.class, "uuid-v7-" + UUID.randomUUID());
        UUID projectId = jdbcTemplate.queryForObject("""
                INSERT INTO project (name, status, created_by, created_at, updated_at)
                VALUES (?, 'ACTIVE', ?, now(), now())
                RETURNING id
                """, UUID.class, "UUID v7 " + UUID.randomUUID(), userId);

        assertThat(userId.version()).isEqualTo(7);
        assertThat(projectId.version()).isEqualTo(7);
        assertThat(jdbcTemplate.queryForObject("SELECT uuid_extract_version(?)", Integer.class, projectId)).isEqualTo(7);
        assertThat(jdbcTemplate.queryForList("""
                SELECT column_default FROM information_schema.columns
                WHERE table_name IN ('app_user', 'project', 'incident', 'incident_event', 'investigation_session',
                                     'investigation_message', 'tool_execution', 'knowledge_base', 'document',
                                     'document_version', 'mcp_template', 'mcp_template_version',
                                     'mcp_connection') AND column_name = 'id'
                """, String.class)).containsOnly("uuidv7()").hasSize(13);
    }

    @Test
    void addsExecutionRecordsToExistingSessionsAndEnforcesScopeAndOutcome() {
        DataSource source = dataSourceFor(freshDatabase("tool_execution_upgrade"));
        Flyway.configure().dataSource(source).target("8").load().migrate();
        JdbcTemplate database = new JdbcTemplate(source);
        UUID actor = database.queryForObject("""
                INSERT INTO app_user (issuer, subject, created_at, updated_at, last_login_at)
                VALUES ('issuer', 'investigator', now(), now(), now()) RETURNING id
                """, UUID.class);
        UUID project = database.queryForObject("""
                INSERT INTO project (name, status, created_by, created_at, updated_at)
                VALUES ('Test', 'ACTIVE', ?, now(), now()) RETURNING id
                """, UUID.class, actor);
        UUID incident = database.queryForObject("""
                INSERT INTO incident (incident_number, project_id, title, description, severity, status,
                                      created_by, investigator_id, created_at, updated_at, version)
                VALUES ('INC-0000-0000-0001', ?, 'Delays', 'Slow payments', 'SEV2', 'INVESTIGATING',
                        ?, ?, now(), now(), 2) RETURNING id
                """, UUID.class, project, actor, actor);
        UUID session = database.queryForObject("""
                INSERT INTO investigation_session (incident_id, is_default, title, model_id, created_by,
                                                   created_at, updated_at, version)
                VALUES (?, false, 'Test', 'model', ?, now(), now(), 1) RETURNING id
                """, UUID.class, incident, actor);

        assertThat(Flyway.configure().dataSource(source).target("9").load().migrate().migrationsExecuted).isOne();
        String insert = """
                INSERT INTO tool_execution (request_id, executed_by, project_id, incident_id, session_id, tool_name, status)
                VALUES (uuidv7(), ?, ?, ?, ?, 'calculate', 'RUNNING')
                """;
        assertThat(database.update(insert, actor, project, incident, session)).isOne();
        assertThatThrownBy(() -> database.update(insert, actor, UUID.randomUUID(), incident, session))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.update(insert, actor, project, incident, UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.update("UPDATE tool_execution SET status = 'FAILED'"))
                .isInstanceOf(DataIntegrityViolationException.class);

        // V10 keeps the existing records and lets one request run several tools.
        assertThat(Flyway.configure().dataSource(source).target("10").load().migrate().migrationsExecuted).isOne();
        String insertForSameRequest = """
                INSERT INTO tool_execution (request_id, executed_by, project_id, incident_id, session_id, tool_name, status)
                SELECT request_id, executed_by, project_id, incident_id, session_id, 'get_incident', 'RUNNING'
                FROM tool_execution
                """;
        assertThat(database.update(insertForSameRequest)).isOne();
        assertThat(database.queryForObject("SELECT count(*) FROM tool_execution", Integer.class)).isEqualTo(2);
    }

    @Test
    void addsKnowledgeBasesToAnExistingProjectAndKeepsReferencesInsideIt() {
        DataSource source = dataSourceFor(freshDatabase("knowledge_base_upgrade"));
        Flyway.configure().dataSource(source).target("10").load().migrate();
        JdbcTemplate database = new JdbcTemplate(source);
        UUID actor = database.queryForObject("""
                INSERT INTO app_user (issuer, subject, created_at, updated_at, last_login_at)
                VALUES ('issuer', 'owner', now(), now(), now()) RETURNING id
                """, UUID.class);
        String insertProject = """
                INSERT INTO project (name, status, created_by, created_at, updated_at)
                VALUES (?, 'ACTIVE', ?, now(), now()) RETURNING id
                """;
        UUID project = database.queryForObject(insertProject, UUID.class, "Commerce", actor);
        UUID otherProject = database.queryForObject(insertProject, UUID.class, "Billing", actor);

        assertThat(Flyway.configure().dataSource(source).target("11").load().migrate().migrationsExecuted).isOne();

        assertThat(database.queryForObject("SELECT count(*) FROM knowledge_base", Long.class)).isZero();
        String insertBase = """
                INSERT INTO knowledge_base (project_id, name, revision, created_by, updated_by, created_at, updated_at)
                VALUES (?, ?, 1, ?, ?, now(), now()) RETURNING id
                """;
        UUID base = database.queryForObject(insertBase, UUID.class, project, "Operations", actor, actor);
        assertThatThrownBy(() -> database.queryForObject(insertBase, UUID.class, project, "operations", actor, actor))
                .isInstanceOf(DataIntegrityViolationException.class);
        database.update("UPDATE knowledge_base SET deleted_at = now() WHERE id = ?", base);
        assertThat(database.queryForObject(insertBase, UUID.class, project, "operations", actor, actor)).isNotNull();

        String insertDocument = """
                INSERT INTO document (project_id, knowledge_base_id, source, revision, created_by, updated_by,
                                      created_at, updated_at)
                VALUES (?, ?, 'MANUAL', 1, ?, ?, now(), now()) RETURNING id
                """;
        UUID document = database.queryForObject(insertDocument, UUID.class, project, base, actor, actor);
        assertThatThrownBy(
                () -> database.queryForObject(insertDocument, UUID.class, otherProject, base, actor, actor))
                .isInstanceOf(DataIntegrityViolationException.class);
        String insertDraft = """
                INSERT INTO document_draft (document_id, project_id, title, document_type, body, revision, created_by,
                                            updated_by, created_at, updated_at)
                VALUES (?, ?, 'Failover', ?, '', 1, ?, ?, now(), now())
                """;
        assertThatThrownBy(() -> database.update(insertDraft, document, otherProject, "RUNBOOK", actor, actor))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.update(insertDraft, document, project, "MEMO", actor, actor))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(database.update(insertDraft, document, project, "RUNBOOK", actor, actor)).isOne();
    }

    @Test
    void addsVersionsToExistingDocumentsAndKeepsThemImmutable() {
        DataSource source = dataSourceFor(freshDatabase("document_version_upgrade"));
        Flyway.configure().dataSource(source).target("12").load().migrate();
        JdbcTemplate database = new JdbcTemplate(source);
        UUID actor = database.queryForObject("""
                INSERT INTO app_user (issuer, subject, created_at, updated_at, last_login_at)
                VALUES ('issuer', 'owner', now(), now(), now()) RETURNING id
                """, UUID.class);
        UUID project = database.queryForObject("""
                INSERT INTO project (name, status, created_by, created_at, updated_at)
                VALUES ('Commerce', 'ACTIVE', ?, now(), now()) RETURNING id
                """, UUID.class, actor);
        UUID base = database.queryForObject("""
                INSERT INTO knowledge_base (project_id, name, revision, created_by, updated_by, created_at, updated_at)
                VALUES (?, 'Operations', 1, ?, ?, now(), now()) RETURNING id
                """, UUID.class, project, actor, actor);
        String insertDocument = """
                INSERT INTO document (project_id, knowledge_base_id, source, revision, created_by, updated_by,
                                      created_at, updated_at)
                VALUES (?, ?, 'MANUAL', 1, ?, ?, now(), now()) RETURNING id
                """;
        UUID document = database.queryForObject(insertDocument, UUID.class, project, base, actor, actor);
        UUID other = database.queryForObject(insertDocument, UUID.class, project, base, actor, actor);

        assertThat(Flyway.configure().dataSource(source).target("13").load().migrate().migrationsExecuted).isOne();

        assertThat(database.queryForObject("SELECT count(*) FROM document WHERE current_version_id IS NULL",
                Long.class)).isEqualTo(2);
        String insertVersion = """
                INSERT INTO document_version (project_id, document_id, version_number, title, document_type, body,
                                              draft_revision, published_by, published_at)
                VALUES (?, ?, ?, 'Failover', 'RUNBOOK', '', 1, ?, now()) RETURNING id
                """;
        UUID version = database.queryForObject(insertVersion, UUID.class, project, document, 1, actor);
        assertThatThrownBy(() -> database.queryForObject(insertVersion, UUID.class, project, document, 1, actor))
                .isInstanceOf(DataIntegrityViolationException.class);
        String makeCurrent = "UPDATE document SET current_version_id = ? WHERE id = ?";
        assertThat(database.update(makeCurrent, version, document)).isOne();
        assertThatThrownBy(() -> database.update(makeCurrent, version, other))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.update("UPDATE document_version SET body = 'Changed'"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> database.update("DELETE FROM document_version"))
                .hasMessageContaining("append-only");
    }

    @Test
    void seedsTheGitHubTemplateOnceIntoAnExistingDatabase() {
        DataSource source = dataSourceFor(freshDatabase("mcp_template_upgrade"));
        Flyway.configure().dataSource(source).target("11").load().migrate();
        JdbcTemplate database = new JdbcTemplate(source);
        Flyway latest = Flyway.configure().dataSource(source).target("12").load();

        assertThat(latest.migrate().migrationsExecuted).isOne();
        assertThat(database.queryForMap("""
                SELECT t.name, t.enabled, v.version_number, v.transport, v.default_url, v.authentication_type,
                       v.headers::text AS headers, v.created_by
                FROM mcp_template t JOIN mcp_template_version v ON v.template_id = t.id
                """))
                .containsEntry("name", "GitHub")
                .containsEntry("enabled", true)
                .containsEntry("version_number", 1L)
                .containsEntry("transport", "STREAMABLE_HTTP")
                .containsEntry("default_url", "https://api.githubcopilot.com/mcp/readonly")
                .containsEntry("authentication_type", "BEARER_TOKEN")
                .containsEntry("headers", "[]")
                .containsEntry("created_by", null);

        database.update("UPDATE mcp_template SET deleted_at = now()");
        assertThat(latest.migrate().migrationsExecuted).isZero();
        assertThat(database.queryForObject("SELECT count(*) FROM mcp_template", Long.class)).isOne();
    }

    @Test
    void keepsMcpTemplateVersionsImmutableAndFreeOfSecrets() {
        DataSource source = dataSourceFor(freshDatabase("mcp_template_rules"));
        Flyway.configure().dataSource(source).load().migrate();
        JdbcTemplate database = new JdbcTemplate(source);
        UUID template = database.queryForObject("SELECT id FROM mcp_template", UUID.class);
        String insert = """
                INSERT INTO mcp_template_version (template_id, version_number, transport, authentication_type, headers,
                                                  created_at)
                VALUES (?, ?, 'STREAMABLE_HTTP', ?, ?::jsonb, now())
                """;

        assertThatThrownBy(() -> database.update("UPDATE mcp_template_version SET description = 'Changed'"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> database.update("DELETE FROM mcp_template_version"))
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> database.update(insert, template, 1, "NONE", "[]"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.update(insert, template, 2, "OAUTH", "[]"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.update(insert, template, 2, "NONE",
                "[{\"name\": \"X-Key\", \"defaultValue\": \"secret\", \"isSecret\": true}]"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(database.update(insert, template, 2, "NONE",
                "[{\"name\": \"X-Key\", \"defaultValue\": null, \"isSecret\": true}]")).isOne();
    }

    @Test
    void keepsMcpConnectionSecretsAndTestResultsConsistent() {
        DataSource source = dataSourceFor(freshDatabase("mcp_connection_rules"));
        Flyway.configure().dataSource(source).target("13").load().migrate();
        JdbcTemplate database = new JdbcTemplate(source);
        UUID actor = database.queryForObject("""
                INSERT INTO app_user (issuer, subject, created_at, updated_at, last_login_at)
                VALUES ('https://idp.example.com', 'owner', now(), now(), now()) RETURNING id
                """, UUID.class);
        UUID project = database.queryForObject("""
                INSERT INTO project (name, status, created_by, created_at, updated_at)
                VALUES ('Checkout', 'ACTIVE', ?, now(), now()) RETURNING id
                """, UUID.class, actor);
        assertThat(Flyway.configure().dataSource(source).target("14").load().migrate().migrationsExecuted).isOne();
        String insert = """
                INSERT INTO mcp_connection (project_id, template_version_id, name, url, headers, encrypted_credentials,
                                            configuration_revision, enabled, test_result, version, created_by,
                                            updated_by, created_at, updated_at)
                SELECT ?, id, ?, 'https://mcp.example.com', ?::jsonb, '\\x00', 1, false, 'UNTESTED', 1, ?, ?, now(), now()
                FROM mcp_template_version
                """;
        String secretHeader = "[{\"name\": \"X-Key\", \"value\": %s, \"isSecret\": true}]";

        assertThat(database.update(insert, project, "GitHub", secretHeader.formatted("null"), actor, actor)).isOne();
        assertThatThrownBy(() -> database.update(insert, project, "Other", secretHeader.formatted("\"key\""), actor, actor))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> database.update(insert, project, "GITHUB", "[]", actor, actor))
                .isInstanceOf(DataIntegrityViolationException.class);

        for (String change : List.of("test_result = 'SUCCESS'",
                "test_result = 'SUCCESS', tested_at = now(), tested_revision = 2",
                "test_result = 'FAILED', tested_at = now(), tested_revision = 1", "encrypted_credentials = NULL",
                "deleted_at = now()", "deleted_at = now(), encrypted_credentials = NULL, enabled = true")) {
            assertThatThrownBy(() -> database.update("UPDATE mcp_connection SET " + change)).as(change)
                    .isInstanceOf(DataIntegrityViolationException.class);
        }

        assertThat(database.update("UPDATE mcp_connection SET deleted_at = now(), encrypted_credentials = NULL"))
                .isOne();
        assertThat(database.update(insert, project, "GitHub", "[]", actor, actor)).isOne();
    }

    @Test
    void leavesAnAlreadyMigratedDatabaseUnchanged() {
        int appliedOnRestart = flyway.migrate().migrationsExecuted;

        assertThat(appliedOnRestart).isZero();
    }

    @Test
    void failsStartupWhenAnAppliedMigrationNoLongerMatchesItsChecksum() {
        String url = freshDatabase("checksum_mismatch_test");

        startupWith(url).run(firstStartup -> assertThat(firstStartup).hasNotFailed());
        // Stands in for editing a migration file that has already been applied.
        new JdbcTemplate(dataSourceFor(url))
                .update("UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'");

        startupWith(url).run(secondStartup -> assertThat(secondStartup).hasFailed());
    }

    @Test
    void failsStartupWhenAMigrationCannotBeApplied() {
        String url = freshDatabase("broken_migration_test");

        startupWith(url).withPropertyValues("spring.flyway.locations=classpath:db/broken-migration")
                .run(startup -> assertThat(startup).hasFailed());
    }

    @Test
    void failsStartupWhenTheDatabaseIsUnreachable() {
        // Port 1 accepts nothing, so this is a connection failure rather than a bad password.
        startupWith("jdbc:postgresql://localhost:1/incident_copilot")
                .run(startup -> assertThat(startup).hasFailed());
    }

    // A context holding only the two auto-configurations that run migrations at startup.
    private ApplicationContextRunner startupWith(String url) {
        return new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class))
                .withPropertyValues("spring.datasource.url=" + url,
                        "spring.datasource.username=" + postgres.getUsername(),
                        "spring.datasource.password=" + postgres.getPassword(),
                        "spring.datasource.hikari.connection-timeout=2000",
                        "spring.datasource.hikari.initialization-fail-timeout=1");
    }

    private String freshDatabase(String databaseName) {
        jdbcTemplate.execute("DROP DATABASE IF EXISTS " + databaseName);
        jdbcTemplate.execute("CREATE DATABASE " + databaseName);
        return "jdbc:postgresql://%s:%d/%s".formatted(postgres.getHost(),
                postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), databaseName);
    }

    private DataSource dataSourceFor(String url) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url);
        dataSource.setUsername(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
        return dataSource;
    }
}
