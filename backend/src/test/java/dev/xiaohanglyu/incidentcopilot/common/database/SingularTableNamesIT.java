package dev.xiaohanglyu.incidentcopilot.common.database;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Permission;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.dto.ProjectView;
import dev.xiaohanglyu.incidentcopilot.access.repository.UserRepository;
import dev.xiaohanglyu.incidentcopilot.access.security.AccessGuard;
import dev.xiaohanglyu.incidentcopilot.access.service.BootstrapAdmin;
import dev.xiaohanglyu.incidentcopilot.access.service.ProjectAdministration;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V5 on a database that was in use: all six tables hold rows at V4, under their plural
 * names, and the backend starts on it. The first-admin setup was completed before, and
 * its admin has since been disabled, so a setup that ran again would grant a new admin.
 */
@SpringBootTest
@ActiveProfiles("test")
class SingularTableNamesIT {

    private static final String ISSUER = "https://idp.example.com/realms/incident-copilot";
    private static final String BOOTSTRAP_SUBJECT = "carol";
    private static final Instant SEEDED_AT = Instant.parse("2026-12-01T08:00:00Z");

    private static final PostgreSQLContainer postgres = PostgresImages.current();

    private static SeededIds seeded;
    private static Map<String, List<String>> contentsAtV4;
    private static Map<String, List<String>> contentsAfterRename;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private Flyway flyway;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BootstrapAdmin bootstrapAdmin;

    @Autowired
    private AccessGuard accessGuard;

    @Autowired
    private ProjectAdministration projectAdministration;

    @DynamicPropertySource
    static void databaseAtV4(DynamicPropertyRegistry registry) {
        if (seeded == null) {
            postgres.start();
            DataSource dataSource = dataSource();
            Flyway.configure().dataSource(dataSource).target("4").load().migrate();
            JdbcTemplate database = new JdbcTemplate(dataSource);
            seeded = seed(database);
            contentsAtV4 = ApplicationTables.contentsBeforeRename(database);
        }

        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("incident-copilot.authentication.issuer-uri", () -> ISSUER);
        registry.add("incident-copilot.access.bootstrap-admin-subject", () -> BOOTSTRAP_SUBJECT);
    }

    @BeforeEach
    void captureTheRenamedTablesOnce() {
        // Before any test writes, so the comparison sees only what V5 left.
        if (contentsAfterRename == null) {
            contentsAfterRename = ApplicationTables.contents(jdbcTemplate);
        }
    }

    @AfterAll
    static void stopDatabase() {
        postgres.stop();
    }

    @Test
    void keepsEveryRowOfAllSixTables() {
        assertThat(contentsAtV4.values()).allSatisfy(rows -> assertThat(rows).isNotEmpty());
        assertThat(contentsAfterRename).isEqualTo(contentsAtV4);
    }

    @Test
    void appliesV5OnceAndNothingOnRestart() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);

        assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13",
                "14");
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    void keepsRefusingInvalidRoleAssignments() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO user_role (user_id, role_code) VALUES (?, 'PROJECT_OWNER')", seeded.bob()))
                .as("a project role assigned globally").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO project_user_role (project_id, user_id, role_code, role_scope)
                VALUES (?, ?, 'ADMIN', 'GLOBAL')
                """, seeded.checkout(), seeded.carol()))
                .as("a global role assigned in a project").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO project_user_role (project_id, user_id, role_code) VALUES (?, ?, 'STAKEHOLDER')",
                seeded.checkout(), seeded.carol()))
                .as("the same assignment twice").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO project_user_role (project_id, user_id, role_code) VALUES (?, ?, 'STAKEHOLDER')",
                seeded.checkout(), UUID.randomUUID()))
                .as("an unknown user").isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void signingInReturnsTheExistingUsersOriginalId() {
        assertThat(userRepository.provision(profile("bob")).id()).isEqualTo(seeded.bob());
    }

    @Test
    void doesNotRunTheFirstAdminSetupAgain() {
        UUID carol = userRepository.provision(profile(BOOTSTRAP_SUBJECT)).id();

        bootstrapAdmin.grantIfEligible(profile(BOOTSTRAP_SUBJECT), carol);

        assertThat(carol).isEqualTo(seeded.carol());
        assertThat(accessGuard.grantsOf(carol).globalRoles()).isEmpty();
        assertThat(jdbcTemplate.queryForList("SELECT name FROM system_initialization", String.class))
                .containsExactly("BOOTSTRAP_ADMIN");
    }

    @Test
    void grantsTheSameAccessThroughExistingMemberships() {
        Grants bob = accessGuard.grantsOf(seeded.bob());
        Grants carol = accessGuard.grantsOf(seeded.carol());

        assertThat(bob.projectRoles()).isEqualTo(Map.of(seeded.checkout(), Set.of(Role.PROJECT_OWNER)));
        assertThat(carol.projectRoles()).isEqualTo(Map.of(seeded.checkout(), Set.of(Role.STAKEHOLDER)));
        assertThatCode(() -> accessGuard.require(seeded.bob(), Permission.MANAGE_PROJECT_MEMBERS, seeded.checkout()))
                .doesNotThrowAnyException();
        assertThatCode(() -> accessGuard.require(seeded.carol(), Permission.VIEW_PROJECT, seeded.checkout()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> accessGuard.require(seeded.carol(), Permission.MANAGE_PROJECT_MEMBERS,
                seeded.checkout())).isInstanceOf(AccessDeniedException.class);
        assertThat(projectAdministration.list(seeded.carol(), new PageQuery(0, 10)).content())
                .extracting(ProjectView::id).containsExactly(seeded.checkout());
    }

    // Data at V4, written with the plural names

    private static SeededIds seed(JdbcTemplate database) {
        UUID alice = insertUser(database, "alice");
        UUID bob = insertUser(database, "bob");
        UUID carol = insertUser(database, BOOTSTRAP_SUBJECT);

        // Alice was the first admin; she has been disabled since.
        database.update("INSERT INTO user_roles (user_id, role_code) VALUES (?, 'ADMIN')", alice);
        database.update("INSERT INTO system_initializations (name, completed_at) VALUES ('BOOTSTRAP_ADMIN', ?)",
                timestamp());
        database.update("UPDATE users SET status = 'DISABLED', disabled_at = ?, disabled_by = ? WHERE id = ?",
                timestamp(), bob, alice);

        UUID checkout = database.queryForObject("""
                INSERT INTO projects (name, status, created_by, created_at, updated_at)
                VALUES ('Checkout', 'ACTIVE', ?, ?, ?)
                RETURNING id
                """, UUID.class, alice, timestamp(), timestamp());
        database.update("INSERT INTO project_user_roles (project_id, user_id, role_code) VALUES (?, ?, 'PROJECT_OWNER')",
                checkout, bob);
        database.update("INSERT INTO project_user_roles (project_id, user_id, role_code) VALUES (?, ?, 'STAKEHOLDER')",
                checkout, carol);

        return new SeededIds(alice, bob, carol, checkout);
    }

    private static UUID insertUser(JdbcTemplate database, String subject) {
        return database.queryForObject("""
                INSERT INTO users (issuer, subject, display_name, email, created_at, updated_at, last_login_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING id
                """, UUID.class, ISSUER, subject, subject, subject + "@example.com",
                timestamp(), timestamp(), timestamp());
    }

    private static Timestamp timestamp() {
        return Timestamp.from(SEEDED_AT);
    }

    private static DataSource dataSource() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(postgres.getJdbcUrl());
        dataSource.setUsername(postgres.getUsername());
        dataSource.setPassword(postgres.getPassword());
        return dataSource;
    }

    private static VerifiedProfile profile(String subject) {
        return new VerifiedProfile(ISSUER, subject, subject, subject + "@example.com");
    }

    private record SeededIds(UUID alice, UUID bob, UUID carol, UUID checkout) {
    }
}
