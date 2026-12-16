package dev.xiaohanglyu.incidentcopilot.common.database;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.dto.CreateProjectRequest;
import dev.xiaohanglyu.incidentcopilot.access.dto.ProjectView;
import dev.xiaohanglyu.incidentcopilot.access.repository.UserRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.Network;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * The local upgrade from PostgreSQL 17.2 to 18.7, as docs/database.md describes it: a
 * 17.2 database at V3 with UUID v4 keys is dumped with 18.7's {@code pg_dump -Fc},
 * restored with {@code pg_restore --exit-on-error} into a separate 18.7 cluster and
 * compared with the source. Only then does the backend start on it and apply V4.
 *
 * <p>Both clusters are containers of this test, so no developer volume is involved.
 */
@SpringBootTest
@ActiveProfiles("test")
class PostgresUpgradeIT {

    private static final String DATABASE = "incident_copilot";
    private static final String OWNER = "incident_copilot";
    private static final String SOURCE_HOST = "source";
    private static final String ARCHIVE = "/tmp/upgrade/incident_copilot.dump";
    private static final String ISSUER = "https://idp.example.com/realms/incident-copilot";
    private static final Instant SEEDED_AT = Instant.parse("2026-11-02T09:30:00Z");
    /** The check docs/database.md runs on both sides before startup. Tests run from backend/. */
    private static final Path CHECK_SCRIPT = Path.of("..", "scripts", "postgres-upgrade-check.sql");

    private static final Network network = Network.newNetwork();
    private static final PostgreSQLContainer source = new PostgreSQLContainer(PostgresImages.UPGRADE_SOURCE)
            .withNetwork(network).withNetworkAliases(SOURCE_HOST)
            .withDatabaseName(DATABASE).withUsername(OWNER);
    private static final PostgreSQLContainer target = PostgresImages.current()
            .withNetwork(network)
            .withDatabaseName(DATABASE).withUsername(OWNER);

    private static Seeded seeded;
    private static Snapshot sourceBeforeUpgrade;
    private static Snapshot restoredBeforeStartup;
    private static String sourceCheck;
    private static String restoredCheck;
    private static Snapshot migratedBeforeAnyTest;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProjectAdministration projectAdministration;

    @Autowired
    private AccessGuard accessGuard;

    /** Runs the upgrade up to the point where the backend may start, then points it at the target. */
    @DynamicPropertySource
    static void upgradedDatabase(DynamicPropertyRegistry registry) throws Exception {
        upgrade();

        registry.add("spring.datasource.url", target::getJdbcUrl);
        registry.add("spring.datasource.username", target::getUsername);
        registry.add("spring.datasource.password", target::getPassword);
    }

    @BeforeEach
    void captureTheMigratedDatabaseOnce() {
        // Before any test adds rows, so the comparison with the source sees only restored data.
        if (migratedBeforeAnyTest == null) {
            migratedBeforeAnyTest = Snapshot.of(jdbcTemplate);
        }
    }

    @AfterAll
    static void stopContainers() {
        target.stop();
        source.stop();
        network.close();
    }

    @Test
    void restoresEveryRowAndTheFlywayHistoryBeforeTheBackendStarts() throws Exception {
        assertThat(restoredBeforeStartup).isEqualTo(sourceBeforeUpgrade);
        assertThat(restoredCheck).isEqualTo(sourceCheck);
        assertThat(sourceCheck.lines()).hasSize(7).allSatisfy(line -> assertThat(line).doesNotContain("example.com"));
        assertThat(sourceBeforeUpgrade.flywayHistory()).extracting(entry -> entry.split("\\|")[0])
                .containsExactly("1", "2", "3");
        assertThat(seeded.userIds()).allSatisfy(id -> assertThat(id.version()).isEqualTo(4));
        assertThat(seeded.projectIds()).allSatisfy(id -> assertThat(id.version()).isEqualTo(4));

        ExecResult mode = target.execInContainer("stat", "-c", "%a", ARCHIVE);
        assertThat(mode.getStdout().strip()).as("archive readable by its owner only").isEqualTo("600");
    }

    @Test
    void appliesOnlyV4AndKeepsTheOriginalV1ToV3Checksums() {
        List<String> history = Snapshot.flywayHistory(jdbcTemplate);

        assertThat(history.subList(0, 3)).isEqualTo(sourceBeforeUpgrade.flywayHistory());
        assertThat(history).hasSize(4);
        assertThat(history.get(3)).startsWith("4|use uuid v7 for primary keys|").endsWith("|t");
        assertThat(flyway.migrate().migrationsExecuted).as("a restart applies nothing").isZero();
    }

    @Test
    void keepsEveryIdAndRelationshipThroughTheMigration() {
        assertThat(migratedBeforeAnyTest.rowCounts()).isEqualTo(sourceBeforeUpgrade.rowCounts());
        assertThat(migratedBeforeAnyTest.users()).isEqualTo(sourceBeforeUpgrade.users());
        assertThat(migratedBeforeAnyTest.relationships()).isEqualTo(sourceBeforeUpgrade.relationships());
    }

    @Test
    void grantsTheSameOwnershipAndRolesAsTheSource() {
        Grants alice = accessGuard.grantsOf(seeded.alice());
        Grants bob = accessGuard.grantsOf(seeded.bob());
        Grants carol = accessGuard.grantsOf(seeded.carol());

        assertThat(alice.globalRoles()).containsExactly(Role.ADMIN);
        assertThat(bob.globalRoles()).isEmpty();
        assertThat(bob.projectRoles()).isEqualTo(Map.of(
                seeded.checkout(), Set.of(Role.PROJECT_OWNER),
                seeded.billing(), Set.of(Role.PROJECT_OWNER, Role.ON_CALL_ENGINEER)));
        assertThat(carol.projectRoles()).isEqualTo(Map.of(seeded.checkout(), Set.of(Role.STAKEHOLDER)));
        assertThat(projectAdministration.find(seeded.checkout()).createdBy()).isEqualTo(seeded.alice());
    }

    @Test
    void generatesUuidV7ForNewUsersAndProjects() {
        UUID dave = userRepository.provision(profile("dave-" + UUID.randomUUID(), "Dave")).id();
        ProjectView project = projectAdministration.create(seeded.alice(),
                new CreateProjectRequest("Search " + UUID.randomUUID(), null, List.of(dave)));

        assertThat(dave.version()).isEqualTo(7);
        assertThat(project.id().version()).isEqualTo(7);
        assertThat(jdbcTemplate.queryForObject("SELECT uuid_extract_version(?)", Integer.class, project.id()))
                .isEqualTo(7);
    }

    @Test
    void signingInAgainReturnsTheOriginalUuidV4() {
        UUID alice = userRepository.provision(profile("alice", "Alice Chen")).id();

        assertThat(alice).isEqualTo(seeded.alice());
        assertThat(alice.version()).isEqualTo(4);
    }

    @Test
    void letsUuidV4UsersReachAUuidV7ProjectAfterSigningInAgain() {
        UUID alice = userRepository.provision(profile("alice", "Alice Chen")).id();
        UUID bob = userRepository.provision(profile("bob", "Bob Diaz")).id();
        ProjectView project = projectAdministration.create(alice,
                new CreateProjectRequest("Payments " + UUID.randomUUID(), null, List.of(bob)));

        assertThat(project.id().version()).isEqualTo(7);
        assertThat(projectAdministration.find(project.id()).createdBy()).isEqualTo(alice);
        assertThat(projectIds(alice)).contains(project.id());
        assertThat(projectIds(bob)).contains(project.id(), seeded.checkout(), seeded.billing());
        assertThatCode(() -> accessGuard.require(bob, Permission.MANAGE_PROJECT_MEMBERS, project.id()))
                .doesNotThrowAnyException();
    }

    @Test
    void leavesTheSourceUsableWhenTheUpgradeFails() throws Exception {
        // A restore into a database that is not empty stops at the first error.
        target.execInContainer("psql", "-U", OWNER, "-d", DATABASE, "-c", "CREATE DATABASE failed_restore");
        target.execInContainer("psql", "-U", OWNER, "-d", "failed_restore", "-c", "CREATE TABLE users (id INT)");
        ExecResult restore = target.execInContainer("pg_restore", "--exit-on-error", "-h", "localhost", "-U", OWNER,
                "-d", "failed_restore", ARCHIVE);
        assertThat(restore.getExitCode()).isNotZero();

        // Migrating 17.2 in place fails at V4, since uuidv7() does not exist there, and startup stops.
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class))
                .withPropertyValues("spring.datasource.url=" + source.getJdbcUrl(),
                        "spring.datasource.username=" + source.getUsername(),
                        "spring.datasource.password=" + source.getPassword())
                .run(startup -> assertThat(startup).hasFailed());

        JdbcTemplate sourceDatabase = new JdbcTemplate(dataSource(source));
        assertThat(Snapshot.of(sourceDatabase)).isEqualTo(sourceBeforeUpgrade);
        UUID written = sourceDatabase.queryForObject("""
                INSERT INTO users (issuer, subject, created_at, updated_at, last_login_at)
                VALUES (?, 'still-writable', now(), now(), now())
                RETURNING id
                """, UUID.class, ISSUER);
        sourceDatabase.update("DELETE FROM users WHERE id = ?", written);
        assertThat(written.version()).isEqualTo(4);
    }

    // The upgrade, step by step

    private static void upgrade() throws Exception {
        if (seeded != null) {
            return;
        }
        source.start();
        target.start();

        // A 17.2 database at V3 with UUID v4 keys, as an older checkout would have left it.
        DataSource sourceData = dataSource(source);
        Flyway.configure().dataSource(sourceData).locations("classpath:db/migration").target("3").load().migrate();
        seeded = seed(new JdbcTemplate(sourceData));
        sourceBeforeUpgrade = Snapshot.of(new JdbcTemplate(sourceData));

        // 18.7's own client exports the source and restores it into the separate 18.7 cluster.
        target.copyFileToContainer(Transferable.of(
                ("*:*:*:" + OWNER + ":" + target.getPassword() + "\n").getBytes(StandardCharsets.UTF_8), 0600),
                "/root/.pgpass");
        run("sh", "-c", "umask 077 && mkdir -p /tmp/upgrade && pg_dump -Fc -h " + SOURCE_HOST + " -U " + OWNER
                + " -d " + DATABASE + " -f " + ARCHIVE);
        run("pg_restore", "--exit-on-error", "-h", "localhost", "-U", OWNER, "-d", DATABASE, ARCHIVE);

        restoredBeforeStartup = Snapshot.of(new JdbcTemplate(dataSource(target)));
        sourceCheck = check(source);
        restoredCheck = check(target);
    }

    private static String check(PostgreSQLContainer container) throws IOException, InterruptedException {
        container.copyFileToContainer(MountableFile.forHostPath(CHECK_SCRIPT), "/tmp/upgrade-check.sql");
        ExecResult result = container.execInContainer("psql", "-At", "-v", "ON_ERROR_STOP=1", "-U", OWNER, "-d",
                DATABASE, "-f", "/tmp/upgrade-check.sql");
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        return result.getStdout();
    }

    private static void run(String... command) throws IOException, InterruptedException {
        ExecResult result = target.execInContainer(command);
        if (result.getExitCode() != 0) {
            throw new IllegalStateException(command[0] + " failed: " + result.getStderr());
        }
    }

    private static Seeded seed(JdbcTemplate database) {
        UUID alice = insertUser(database, "alice", "Alice Chen");
        UUID bob = insertUser(database, "bob", "Bob Diaz");
        UUID carol = insertUser(database, "carol", "Carol Evans");
        database.update("INSERT INTO user_roles (user_id, role_code) VALUES (?, 'ADMIN')", alice);
        UUID checkout = insertProject(database, "Checkout", "ACTIVE", alice);
        UUID billing = insertProject(database, "Billing", "ACTIVE", alice);

        grant(database, checkout, bob, "PROJECT_OWNER");
        grant(database, checkout, carol, "STAKEHOLDER");
        grant(database, billing, bob, "PROJECT_OWNER");
        grant(database, billing, bob, "ON_CALL_ENGINEER");

        return new Seeded(alice, bob, carol, checkout, billing);
    }

    private static UUID insertUser(JdbcTemplate database, String subject, String name) {
        return database.queryForObject("""
                INSERT INTO users (issuer, subject, display_name, email, created_at, updated_at, last_login_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, UUID.class, ISSUER, subject, name, subject + "@example.com",
                timestamp(), timestamp(), timestamp());
    }

    private static UUID insertProject(JdbcTemplate database, String name, String status, UUID createdBy) {
        return database.queryForObject("""
                INSERT INTO projects (name, description, status, created_by, created_at, updated_at)
                VALUES (?, 'Seeded on 17.2', ?, ?, ?, ?)
                RETURNING id
                """, UUID.class, name, status, createdBy, timestamp(), timestamp());
    }

    private static void grant(JdbcTemplate database, UUID projectId, UUID userId, String role) {
        database.update("INSERT INTO project_user_roles (project_id, user_id, role_code) VALUES (?, ?, ?)",
                projectId, userId, role);
    }

    private static java.sql.Timestamp timestamp() {
        return java.sql.Timestamp.from(SEEDED_AT);
    }

    private static DataSource dataSource(PostgreSQLContainer container) {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(container.getJdbcUrl());
        dataSource.setUsername(container.getUsername());
        dataSource.setPassword(container.getPassword());
        return dataSource;
    }

    private static VerifiedProfile profile(String subject, String name) {
        return new VerifiedProfile(ISSUER, subject, name, subject + "@example.com");
    }

    private List<UUID> projectIds(UUID actorId) {
        return projectAdministration.list(actorId, Map.of("size", "100")).content().stream()
                .map(ProjectView::id).toList();
    }

    private record Seeded(UUID alice, UUID bob, UUID carol, UUID checkout, UUID billing) {

        List<UUID> userIds() {
            return List.of(alice, bob, carol);
        }

        List<UUID> projectIds() {
            return List.of(checkout, billing);
        }
    }

    /** What must survive the upgrade: row counts, user identities, references, and Flyway history. */
    private record Snapshot(Map<String, Long> rowCounts, List<String> users, List<String> relationships,
            List<String> flywayHistory) {

        static Snapshot of(JdbcTemplate database) {
            Map<String, Long> rowCounts = new LinkedHashMap<>();
            for (String table : database.queryForList("""
                    SELECT table_name FROM information_schema.tables
                    WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                    ORDER BY table_name
                    """, String.class)) {
                rowCounts.put(table, database.queryForObject("SELECT count(*) FROM " + table, Long.class));
            }

            List<String> users = database.queryForList("""
                    SELECT concat_ws('|', id, issuer, subject, display_name, email, status) FROM users ORDER BY id
                    """, String.class);

            List<String> relationships = new ArrayList<>();
            relationships.addAll(database.queryForList("""
                    SELECT concat_ws('|', 'project', id, name, status, created_by) FROM projects ORDER BY id
                    """, String.class));
            relationships.addAll(database.queryForList("""
                    SELECT concat_ws('|', 'global', user_id, role_code) FROM user_roles ORDER BY user_id, role_code
                    """, String.class));
            relationships.addAll(database.queryForList("""
                    SELECT concat_ws('|', 'member', project_id, user_id, role_code) FROM project_user_roles
                    ORDER BY project_id, user_id, role_code
                    """, String.class));

            return new Snapshot(rowCounts, users, relationships, flywayHistory(database));
        }

        static List<String> flywayHistory(JdbcTemplate database) {
            return database.queryForList("""
                    SELECT concat_ws('|', version, lower(description), script, checksum, success)
                    FROM flyway_schema_history ORDER BY installed_rank
                    """, String.class);
        }
    }
}
