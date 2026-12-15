package dev.xiaohanglyu.incidentcopilot.access.repository;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Grants;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.dto.RoleAssignment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads an actor's role assignments and a project's status, as access decisions need them. */
@Repository
public class GrantRepository {

    private final JdbcClient jdbcClient;

    GrantRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Grants findGrants(UUID userId) {
        Set<Role> globalRoles = EnumSet.noneOf(Role.class);
        jdbcClient.sql("SELECT role_code FROM user_roles WHERE user_id = :userId")
                .param("userId", userId)
                .query(String.class)
                .list()
                .forEach(code -> Role.fromCode(code).ifPresent(globalRoles::add));
        Map<UUID, Set<Role>> projectRoles = new HashMap<>();
        jdbcClient.sql("SELECT project_id, role_code FROM project_user_roles WHERE user_id = :userId")
                .param("userId", userId)
                .query((row, rowNumber) -> {
                    UUID projectId = row.getObject("project_id", UUID.class);
                    Role.fromCode(row.getString("role_code")).ifPresent(role -> projectRoles
                            .computeIfAbsent(projectId, key -> EnumSet.noneOf(Role.class)).add(role));
                    return projectId;
                })
                .list();
        return new Grants(userId, globalRoles, projectRoles);
    }

    /** Global roles, plus project roles in active projects only, as discovery shows them. */
    public List<RoleAssignment> findDiscoverableRoles(UUID userId) {
        return jdbcClient.sql("""
                SELECT role_code, NULL::uuid AS project_id FROM user_roles WHERE user_id = :userId
                UNION
                SELECT r.role_code, r.project_id FROM project_user_roles r JOIN projects p ON p.id = r.project_id
                WHERE r.user_id = :userId AND p.status = 'ACTIVE'
                """)
                .param("userId", userId)
                .query((row, rowNumber) -> new RoleAssignment(Role.valueOf(row.getString("role_code")),
                        row.getObject("project_id", UUID.class)))
                .list();
    }

    public Optional<AccountStatus> findProjectStatus(UUID projectId) {
        return jdbcClient.sql("SELECT status FROM projects WHERE id = :id")
                .param("id", projectId)
                .query(String.class)
                .optional()
                .map(AccountStatus::valueOf);
    }
}
