package dev.xiaohanglyu.incidentcopilot.access.repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The access schema from V3, under the singular names V5 gave it: it keeps existing
 * users, and its constraints refuse duplicate assignments, unknown references, roles of
 * the wrong scope, and invalid statuses.
 *
 * <p>Runs Flyway against its own PostgreSQL, so the upgrade from V2 starts from a real
 * V2 database, with that version's table names.
 */
@Testcontainers
class AccessSchemaIT {

    @Container
    static final PostgreSQLContainer postgres = PostgresImages.current();

    private static JdbcClient jdbc;

    @BeforeAll
    static void migrate() {
        DataSource dataSource = dataSource();
        Flyway.configure().dataSource(dataSource).load().migrate();
        jdbc = JdbcClient.create(dataSource);
    }

    @Test
    void keepsExistingUsersActiveWithSessionVersionZeroAndNoRoles() {
        DataSource dataSource = dataSource();
        Flyway.configure().dataSource(dataSource).schemas("upgrade_from_v2").target("2").load().migrate();
        JdbcClient upgrade = JdbcClient.create(dataSource);
        UUID userId = upgrade.sql("""
                INSERT INTO upgrade_from_v2.users (issuer, subject, display_name, email, created_at, updated_at, last_login_at)
                VALUES ('https://idp.example.com', 'existing', 'Existing User', 'existing@example.com', now(), now(), now())
                RETURNING id
                """).query(UUID.class).single();

        Flyway.configure().dataSource(dataSource).schemas("upgrade_from_v2").load().migrate();

        Map<String, Object> user = upgrade.sql("SELECT * FROM upgrade_from_v2.app_user WHERE id = :id")
                .param("id", userId).query().singleRow();
        assertThat(user).containsEntry("display_name", "Existing User").containsEntry("status", "ACTIVE")
                .containsEntry("session_version", 0L).containsEntry("disabled_at", null)
                .containsEntry("disabled_by", null);
        assertThat(upgrade.sql("SELECT count(*) FROM upgrade_from_v2.user_role").query(Long.class).single()).isZero();
    }

    @Test
    void seedsExactlyTheFourRolesWithTheirScopes() {
        List<String> roles = jdbc.sql("SELECT code || ':' || scope FROM role ORDER BY code").query(String.class).list();

        assertThat(roles).containsExactly("ADMIN:GLOBAL", "ON_CALL_ENGINEER:PROJECT", "PROJECT_OWNER:PROJECT",
                "STAKEHOLDER:PROJECT");
    }

    @Test
    void refusesADuplicateGlobalAssignment() {
        UUID userId = newUser();
        jdbc.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'ADMIN')").param("id", userId).update();

        assertThatThrownBy(() -> jdbc.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'ADMIN')")
                .param("id", userId).update()).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void refusesADuplicateProjectAssignment() {
        UUID userId = newUser();
        UUID projectId = newProject(userId);
        assignInProject(projectId, userId, "STAKEHOLDER");

        assertThatThrownBy(() -> assignInProject(projectId, userId, "STAKEHOLDER"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void refusesAssignmentsToUnknownUsersProjectsAndRoles() {
        UUID userId = newUser();
        UUID projectId = newProject(userId);

        assertThatThrownBy(() -> jdbc.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'ADMIN')")
                .param("id", UUID.randomUUID()).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> assignInProject(UUID.randomUUID(), userId, "STAKEHOLDER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> assignInProject(projectId, UUID.randomUUID(), "STAKEHOLDER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> assignInProject(projectId, userId, "SUPERUSER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> newProject(UUID.randomUUID())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void refusesARoleOfTheWrongScope() {
        UUID userId = newUser();
        UUID projectId = newProject(userId);

        assertThatThrownBy(() -> assignInProject(projectId, userId, "ADMIN"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'PROJECT_OWNER')")
                .param("id", userId).update()).isInstanceOf(DataIntegrityViolationException.class);
        // Claiming the other scope explicitly does not get around it.
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO project_user_role (project_id, user_id, role_code, role_scope)
                VALUES (:projectId, :userId, 'ADMIN', 'GLOBAL')
                """).param("projectId", projectId).param("userId", userId).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO user_role (user_id, role_code, role_scope) VALUES (:id, 'PROJECT_OWNER', 'PROJECT')
                """).param("id", userId).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void refusesAnUnknownStatusAndADisabledAccountWithoutActorAndTime() {
        UUID userId = newUser();
        UUID adminId = newUser();

        assertThatThrownBy(() -> jdbc.sql("UPDATE app_user SET status = 'LOCKED' WHERE id = :id").param("id", userId)
                .update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("UPDATE app_user SET status = 'DISABLED' WHERE id = :id").param("id", userId)
                .update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("UPDATE app_user SET disabled_at = now() WHERE id = :id").param("id", userId)
                .update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.sql("""
                UPDATE app_user SET status = 'DISABLED', disabled_at = now(), disabled_by = :adminId WHERE id = :id
                """).param("id", userId).param("adminId", adminId).update()).isEqualTo(1);
        UUID projectId = newProject(adminId);
        assertThatThrownBy(() -> jdbc.sql("UPDATE project SET status = 'ARCHIVED' WHERE id = :id")
                .param("id", projectId).update()).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void refusesABlankLongOrDuplicateProjectName() {
        UUID userId = newUser();
        String name = "Project " + UUID.randomUUID();
        newProject(userId, name);

        assertThatThrownBy(() -> newProject(userId, name)).isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> newProject(userId, "   ")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> newProject(userId, "x".repeat(101)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void recordsAOneTimeInitializationOnlyOnce() {
        jdbc.sql("INSERT INTO system_initialization (name, completed_at) VALUES ('ONCE', now())").update();

        assertThatThrownBy(() -> jdbc.sql("INSERT INTO system_initialization (name, completed_at) VALUES ('ONCE', now())")
                .update()).isInstanceOf(DuplicateKeyException.class);
    }

    private static UUID newUser() {
        return jdbc.sql("""
                INSERT INTO app_user (issuer, subject, created_at, updated_at, last_login_at)
                VALUES ('https://idp.example.com', :subject, now(), now(), now())
                RETURNING id
                """).param("subject", UUID.randomUUID().toString()).query(UUID.class).single();
    }

    private static UUID newProject(UUID createdBy) {
        return newProject(createdBy, "Project " + UUID.randomUUID());
    }

    private static UUID newProject(UUID createdBy, String name) {
        return jdbc.sql("""
                INSERT INTO project (name, status, created_by, created_at, updated_at)
                VALUES (:name, 'ACTIVE', :createdBy, now(), now())
                RETURNING id
                """).param("name", name).param("createdBy", createdBy).query(UUID.class).single();
    }

    private static void assignInProject(UUID projectId, UUID userId, String roleCode) {
        jdbc.sql("INSERT INTO project_user_role (project_id, user_id, role_code) VALUES (:projectId, :userId, :role)")
                .param("projectId", projectId).param("userId", userId).param("role", roleCode).update();
    }

    private static DataSource dataSource() {
        return new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }
}
