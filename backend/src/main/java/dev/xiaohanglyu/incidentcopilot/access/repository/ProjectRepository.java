package dev.xiaohanglyu.incidentcopilot.access.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.dto.MemberView;
import dev.xiaohanglyu.incidentcopilot.access.dto.ProjectView;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Projects and their members, who are the users holding at least one role in them. */
@Repository
public class ProjectRepository {

    private final JdbcClient jdbcClient;

    ProjectRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<ProjectView> find(UUID projectId) {
        return jdbcClient.sql("SELECT * FROM projects WHERE id = :id")
                .param("id", projectId)
                .query(ProjectRepository::projectOf)
                .optional();
    }

    public boolean isNameTaken(String name) {
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM projects WHERE name = :name)")
                .param("name", name)
                .query(Boolean.class)
                .single();
    }

    public boolean isNameTakenByAnother(String name, UUID projectId) {
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM projects WHERE name = :name AND id <> :id)")
                .param("name", name)
                .param("id", projectId)
                .query(Boolean.class)
                .single();
    }

    public ProjectView create(String name, String description, UUID createdBy) {
        return jdbcClient.sql("""
                INSERT INTO projects (name, description, status, created_by, created_at, updated_at)
                VALUES (:name, :description, 'ACTIVE', :createdBy, now(), now())
                RETURNING *
                """)
                .param("name", name)
                .param("description", description)
                .param("createdBy", createdBy)
                .query(ProjectRepository::projectOf)
                .single();
    }

    public void updateMetadata(UUID projectId, String name, String description) {
        jdbcClient.sql("UPDATE projects SET name = :name, description = :description, updated_at = now() WHERE id = :id")
                .param("id", projectId)
                .param("name", name)
                .param("description", description)
                .update();
    }

    public void updateStatus(UUID projectId, AccountStatus status) {
        jdbcClient.sql("UPDATE projects SET status = :status, updated_at = now() WHERE id = :id")
                .param("id", projectId)
                .param("status", status.name())
                .update();
    }

    /** Every project, newest first. */
    public PageResponse<ProjectView> listAll(PageQuery page) {
        long total = jdbcClient.sql("SELECT count(*) FROM projects").query(Long.class).single();
        List<ProjectView> projects = jdbcClient.sql("""
                SELECT * FROM projects ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset
                """)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(ProjectRepository::projectOf)
                .list();
        return PageResponse.of(projects, page, total);
    }

    /** The active projects this user holds a role in, newest first. */
    public PageResponse<ProjectView> listActiveMemberships(UUID userId, PageQuery page) {
        String where = """
                 WHERE p.status = 'ACTIVE'
                   AND EXISTS (SELECT 1 FROM project_user_roles r WHERE r.project_id = p.id AND r.user_id = :userId)
                """;
        long total = jdbcClient.sql("SELECT count(*) FROM projects p" + where)
                .param("userId", userId)
                .query(Long.class)
                .single();
        List<ProjectView> projects = jdbcClient.sql("SELECT p.* FROM projects p" + where
                + " ORDER BY p.created_at DESC, p.id LIMIT :limit OFFSET :offset")
                .param("userId", userId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(ProjectRepository::projectOf)
                .list();
        return PageResponse.of(projects, page, total);
    }

    /** This project's members with their roles here only, by user ID. */
    public PageResponse<MemberView> listMembers(UUID projectId, PageQuery page) {
        long total = jdbcClient.sql("SELECT count(DISTINCT user_id) FROM project_user_roles WHERE project_id = :projectId")
                .param("projectId", projectId)
                .query(Long.class)
                .single();
        List<MemberView> members = jdbcClient.sql("""
                SELECT u.id, u.display_name, u.email, u.status,
                       string_agg(r.role_code, ',' ORDER BY r.role_code) AS roles
                FROM project_user_roles r JOIN users u ON u.id = r.user_id
                WHERE r.project_id = :projectId
                GROUP BY u.id, u.display_name, u.email, u.status
                ORDER BY u.id
                LIMIT :limit OFFSET :offset
                """)
                .param("projectId", projectId)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query((row, rowNumber) -> new MemberView(Rows.uuid(row, "id"), row.getString("display_name"),
                        row.getString("email"), Rows.status(row, "status"), Rows.roles(row, "roles")))
                .list();
        return PageResponse.of(members, page, total);
    }

    /** One member with their roles in this project, as {@link #listMembers} shows them. */
    public Optional<MemberView> findMember(UUID projectId, UUID userId) {
        return jdbcClient.sql("""
                SELECT u.id, u.display_name, u.email, u.status,
                       string_agg(r.role_code, ',' ORDER BY r.role_code) AS roles
                FROM project_user_roles r JOIN users u ON u.id = r.user_id
                WHERE r.project_id = :projectId AND r.user_id = :userId
                GROUP BY u.id, u.display_name, u.email, u.status
                """)
                .param("projectId", projectId)
                .param("userId", userId)
                .query((row, rowNumber) -> new MemberView(Rows.uuid(row, "id"), row.getString("display_name"),
                        row.getString("email"), Rows.status(row, "status"), Rows.roles(row, "roles")))
                .optional();
    }

    public Set<Role> findMemberRoles(UUID projectId, UUID userId) {
        return Set.copyOf(jdbcClient.sql("""
                SELECT role_code FROM project_user_roles WHERE project_id = :projectId AND user_id = :userId
                """)
                .param("projectId", projectId)
                .param("userId", userId)
                .query(String.class)
                .list()
                .stream()
                .map(Role::valueOf)
                .toList());
    }

    /** Makes the member's roles in this project exactly these; repeating it changes nothing. */
    public void replaceMemberRoles(UUID projectId, UUID userId, Set<Role> roles) {
        jdbcClient.sql("""
                DELETE FROM project_user_roles
                WHERE project_id = :projectId AND user_id = :userId AND NOT (role_code = ANY (:codes))
                """)
                .param("projectId", projectId)
                .param("userId", userId)
                .param("codes", roles.stream().map(Role::name).toArray(String[]::new))
                .update();
        for (Role role : roles) {
            jdbcClient.sql("""
                    INSERT INTO project_user_roles (project_id, user_id, role_code) VALUES (:projectId, :userId, :code)
                    ON CONFLICT DO NOTHING
                    """)
                    .param("projectId", projectId)
                    .param("userId", userId)
                    .param("code", role.name())
                    .update();
        }
    }

    public void removeMember(UUID projectId, UUID userId) {
        jdbcClient.sql("DELETE FROM project_user_roles WHERE project_id = :projectId AND user_id = :userId")
                .param("projectId", projectId)
                .param("userId", userId)
                .update();
    }

    public boolean hasActiveOwner(UUID projectId) {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM project_user_roles r JOIN users u ON u.id = r.user_id
                               WHERE r.project_id = :projectId AND r.role_code = 'PROJECT_OWNER' AND u.status = 'ACTIVE')
                """)
                .param("projectId", projectId)
                .query(Boolean.class)
                .single();
    }

    public boolean hasActiveOwnerOtherThan(UUID projectId, UUID userId) {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM project_user_roles r JOIN users u ON u.id = r.user_id
                               WHERE r.project_id = :projectId AND r.role_code = 'PROJECT_OWNER'
                                 AND u.status = 'ACTIVE' AND u.id <> :userId)
                """)
                .param("projectId", projectId)
                .param("userId", userId)
                .query(Boolean.class)
                .single();
    }

    private static ProjectView projectOf(ResultSet row, int rowNumber) throws SQLException {
        return new ProjectView(Rows.uuid(row, "id"), row.getString("name"), row.getString("description"),
                Rows.status(row, "status"), Rows.uuid(row, "created_by"), Rows.instant(row, "created_at"),
                Rows.instant(row, "updated_at"));
    }
}
