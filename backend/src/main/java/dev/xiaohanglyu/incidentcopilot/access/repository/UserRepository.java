package dev.xiaohanglyu.incidentcopilot.access.repository;

import java.util.Optional;
import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountState;
import dev.xiaohanglyu.incidentcopilot.access.domain.ProvisionedUser;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserProfile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores local users in the {@code users} table, as sign-in and session checks need them. */
@Repository
public class UserRepository {

    /*
     * One statement, so one transaction: concurrent first sign-ins for the same identity
     * meet at the unique constraint, and the loser updates the winner's row and gets its
     * id back. now() is fixed for the transaction, so a new row's three timestamps match.
     *
     * An omitted profile claim (NULL) keeps the stored value. updated_at moves only when a
     * stored profile value actually changes; last_login_at moves on every sign-in.
     *
     * A disabled account is left untouched: the conditional update returns no row, so a
     * sign-in can neither synchronize its profile nor record a login.
     */
    private static final String PROVISION_SQL = """
            INSERT INTO app_user (issuer, subject, display_name, email, created_at, updated_at, last_login_at)
            VALUES (:issuer, :subject, :displayName, :email, now(), now(), now())
            ON CONFLICT (issuer, subject) DO UPDATE SET
                display_name = COALESCE(EXCLUDED.display_name, app_user.display_name),
                email = COALESCE(EXCLUDED.email, app_user.email),
                updated_at = CASE
                    WHEN COALESCE(EXCLUDED.display_name, app_user.display_name) IS DISTINCT FROM app_user.display_name
                      OR COALESCE(EXCLUDED.email, app_user.email) IS DISTINCT FROM app_user.email
                    THEN EXCLUDED.updated_at
                    ELSE app_user.updated_at
                END,
                last_login_at = EXCLUDED.last_login_at
            WHERE app_user.status = 'ACTIVE'
            RETURNING id, status, session_version
            """;

    private final JdbcClient jdbcClient;

    public UserRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Creates the local user for this identity on first sign-in, or synchronizes its
     * profile on a later one, and records the sign-in. A disabled account is returned as
     * it is, unchanged.
     *
     * @return the local user, with the same id for every sign-in of the identity
     */
    public ProvisionedUser provision(VerifiedProfile profile) {
        return jdbcClient.sql(PROVISION_SQL)
                .param("issuer", profile.issuer())
                .param("subject", profile.subject())
                .param("displayName", profile.displayName())
                .param("email", profile.email())
                .query(ProvisionedUser.class)
                .optional()
                .orElseGet(() -> jdbcClient.sql("""
                        SELECT id, status, session_version FROM app_user WHERE issuer = :issuer AND subject = :subject
                        """)
                        .param("issuer", profile.issuer())
                        .param("subject", profile.subject())
                        .query(ProvisionedUser.class)
                        .single());
    }

    /** The account's status and session version, as a protected request must check them. */
    public Optional<AccountState> findAccountState(UUID userId) {
        return jdbcClient.sql("SELECT status, session_version FROM app_user WHERE id = :id")
                .param("id", userId)
                .query(AccountState.class)
                .optional();
    }

    public Optional<UserProfile> findProfile(UUID userId) {
        return jdbcClient.sql("SELECT id, display_name, email FROM app_user WHERE id = :id")
                .param("id", userId)
                .query(UserProfile.class)
                .optional();
    }
}
