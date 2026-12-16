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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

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

        assertThat(versions).containsExactly("1", "2", "3", "4");
        assertThat(jdbcTemplate.queryForObject("SHOW server_version", String.class)).startsWith("18.7");
    }

    @Test
    void generatesUuidV7KeysForNewUsersAndProjects() {
        UUID userId = jdbcTemplate.queryForObject("""
                INSERT INTO users (issuer, subject, created_at, updated_at, last_login_at)
                VALUES ('https://idp.example.com', ?, now(), now(), now())
                RETURNING id
                """, UUID.class, "uuid-v7-" + UUID.randomUUID());
        UUID projectId = jdbcTemplate.queryForObject("""
                INSERT INTO projects (name, status, created_by, created_at, updated_at)
                VALUES (?, 'ACTIVE', ?, now(), now())
                RETURNING id
                """, UUID.class, "UUID v7 " + UUID.randomUUID(), userId);

        assertThat(userId.version()).isEqualTo(7);
        assertThat(projectId.version()).isEqualTo(7);
        assertThat(jdbcTemplate.queryForObject("SELECT uuid_extract_version(?)", Integer.class, projectId)).isEqualTo(7);
        assertThat(jdbcTemplate.queryForList("""
                SELECT column_default FROM information_schema.columns
                WHERE table_name IN ('users', 'projects') AND column_name = 'id'
                """, String.class)).containsExactly("uuidv7()", "uuidv7()");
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

    /** A context holding only the two auto-configurations that run migrations at startup. */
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

    /** Creates an empty database on the same container and returns its JDBC URL. */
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
