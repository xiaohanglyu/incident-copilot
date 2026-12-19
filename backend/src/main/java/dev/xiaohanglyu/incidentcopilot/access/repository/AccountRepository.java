package dev.xiaohanglyu.incidentcopilot.access.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.Role;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserDetail;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserSearch;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserSummary;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageQuery;
import dev.xiaohanglyu.incidentcopilot.common.pagination.PageResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Admin reads and writes of local accounts and their global roles. */
@Repository
public class AccountRepository {

    // Aggregated per user, so a user listed once carries all their global roles.
    private static final String GLOBAL_ROLES = """
            (SELECT string_agg(r.role_code, ',' ORDER BY r.role_code) FROM user_role r WHERE r.user_id = u.id)
            """;

    private final JdbcClient jdbcClient;

    AccountRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public PageResponse<UserSummary> search(UserSearch search, PageQuery page) {
        StringBuilder where = new StringBuilder(" WHERE TRUE");
        Map<String, Object> params = new LinkedHashMap<>();
        if (search.id() != null) {
            where.append(" AND u.id = :id");
            params.put("id", search.id());
        }
        if (search.displayName() != null) {
            where.append(" AND lower(u.display_name) = lower(:displayName)");
            params.put("displayName", search.displayName());
        }
        if (search.email() != null) {
            where.append(" AND lower(u.email) = lower(:email)");
            params.put("email", search.email());
        }
        if (search.status() != null) {
            where.append(" AND u.status = :status");
            params.put("status", search.status().name());
        }
        if (search.role() != null) {
            // EXISTS, not a join, so a user with the role in several places is listed once.
            where.append("""
                     AND (EXISTS (SELECT 1 FROM user_role r WHERE r.user_id = u.id AND r.role_code = :role)
                       OR EXISTS (SELECT 1 FROM project_user_role r WHERE r.user_id = u.id AND r.role_code = :role))
                    """);
            params.put("role", search.role().name());
        }
        long total = jdbcClient.sql("SELECT count(*) FROM app_user u" + where).params(params).query(Long.class).single();
        List<UserSummary> users = jdbcClient.sql("""
                SELECT u.id, u.display_name, u.email, u.status, u.last_login_at, u.created_at,
                """ + GLOBAL_ROLES + " AS global_roles FROM app_user u" + where
                + " ORDER BY " + search.orderBy() + ", u.id LIMIT :limit OFFSET :offset")
                .params(params)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(AccountRepository::summaryOf)
                .list();
        return PageResponse.of(users, page, total);
    }

    public Optional<UserDetail> findDetail(UUID userId) {
        return jdbcClient.sql("SELECT u.*, " + GLOBAL_ROLES + " AS global_roles FROM app_user u WHERE u.id = :id")
                .param("id", userId)
                .query((row, rowNumber) -> new UserDetail(Rows.uuid(row, "id"), row.getString("display_name"),
                        row.getString("email"), Rows.status(row, "status"), Rows.roles(row, "global_roles"),
                        Rows.instant(row, "last_login_at"), Rows.instant(row, "created_at"),
                        Rows.instant(row, "updated_at"), Rows.instant(row, "disabled_at"),
                        Rows.uuid(row, "disabled_by")))
                .optional();
    }

    public Optional<AccountStatus> findStatus(UUID userId) {
        return jdbcClient.sql("SELECT status FROM app_user WHERE id = :id")
                .param("id", userId)
                .query(String.class)
                .optional()
                .map(AccountStatus::valueOf);
    }

    /**
     * The IDs of every account, disabled ones included, whose email is this complete
     * address ignoring case. Emails can repeat, so there may be several.
     */
    public List<UUID> findIdsByEmail(String email) {
        return jdbcClient.sql("SELECT id FROM app_user WHERE lower(email) = lower(:email) ORDER BY id")
                .param("email", email)
                .query(UUID.class)
                .list();
    }

    public void replaceGlobalRoles(UUID userId, Set<Role> roles) {
        List<String> codes = new ArrayList<>(roles.stream().map(Role::name).toList());
        jdbcClient.sql("DELETE FROM user_role WHERE user_id = :userId AND NOT (role_code = ANY (:codes))")
                .param("userId", userId)
                .param("codes", codes.toArray(String[]::new))
                .update();
        for (String code : codes) {
            jdbcClient.sql("INSERT INTO user_role (user_id, role_code) VALUES (:userId, :code) ON CONFLICT DO NOTHING")
                    .param("userId", userId)
                    .param("code", code)
                    .update();
        }
    }

    public boolean isActiveAdmin(UUID userId) {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM user_role r JOIN app_user u ON u.id = r.user_id
                               WHERE r.user_id = :userId AND r.role_code = 'ADMIN' AND u.status = 'ACTIVE')
                """).param("userId", userId).query(Boolean.class).single();
    }

    /** Whether an active admin other than this user exists, counting distinct users. */
    public boolean hasOtherActiveAdmin(UUID userId) {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM user_role r JOIN app_user u ON u.id = r.user_id
                               WHERE r.role_code = 'ADMIN' AND u.status = 'ACTIVE' AND u.id <> :userId)
                """).param("userId", userId).query(Boolean.class).single();
    }

    /** Whether this user is the only active owner of any active project. */
    public boolean isLastActiveOwnerOfAnyProject(UUID userId) {
        return jdbcClient.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM project_user_role mine JOIN project p ON p.id = mine.project_id
                    WHERE mine.user_id = :userId AND mine.role_code = 'PROJECT_OWNER' AND p.status = 'ACTIVE'
                      AND NOT EXISTS (
                          SELECT 1 FROM project_user_role other JOIN app_user u ON u.id = other.user_id
                          WHERE other.project_id = mine.project_id AND other.role_code = 'PROJECT_OWNER'
                            AND other.user_id <> :userId AND u.status = 'ACTIVE'))
                """).param("userId", userId).query(Boolean.class).single();
    }

    /** Disables the account and raises its session version, which ends all its sessions. */
    public void disable(UUID userId, UUID actorId) {
        jdbcClient.sql("""
                UPDATE app_user SET status = 'DISABLED', disabled_at = now(), disabled_by = :actorId,
                                 session_version = session_version + 1
                WHERE id = :userId
                """).param("userId", userId).param("actorId", actorId).update();
    }

    public void enable(UUID userId) {
        jdbcClient.sql("UPDATE app_user SET status = 'ACTIVE', disabled_at = NULL, disabled_by = NULL WHERE id = :userId")
                .param("userId", userId)
                .update();
    }

    private static UserSummary summaryOf(ResultSet row, int rowNumber) throws SQLException {
        return new UserSummary(Rows.uuid(row, "id"), row.getString("display_name"), row.getString("email"),
                Rows.status(row, "status"), Rows.roles(row, "global_roles"), Rows.instant(row, "last_login_at"),
                Rows.instant(row, "created_at"));
    }
}
