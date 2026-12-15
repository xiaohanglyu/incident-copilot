package dev.xiaohanglyu.incidentcopilot.user;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Stores local users in the {@code users} table. */
@Repository
public class UserRepository {

    /*
     * One statement, so one transaction: concurrent first sign-ins for the same identity
     * meet at the unique constraint, and the loser updates the winner's row and gets its
     * id back. now() is fixed for the transaction, so a new row's three timestamps match.
     *
     * An omitted profile claim (NULL) keeps the stored value. updated_at moves only when a
     * stored profile value actually changes; last_login_at moves on every sign-in.
     */
    private static final String PROVISION_SQL = """
            INSERT INTO users (issuer, subject, display_name, email, created_at, updated_at, last_login_at)
            VALUES (:issuer, :subject, :displayName, :email, now(), now(), now())
            ON CONFLICT (issuer, subject) DO UPDATE SET
                display_name = COALESCE(EXCLUDED.display_name, users.display_name),
                email = COALESCE(EXCLUDED.email, users.email),
                updated_at = CASE
                    WHEN COALESCE(EXCLUDED.display_name, users.display_name) IS DISTINCT FROM users.display_name
                      OR COALESCE(EXCLUDED.email, users.email) IS DISTINCT FROM users.email
                    THEN EXCLUDED.updated_at
                    ELSE users.updated_at
                END,
                last_login_at = EXCLUDED.last_login_at
            RETURNING id
            """;

    private final JdbcClient jdbcClient;

    public UserRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Creates the local user for this identity on first sign-in, or synchronizes its
     * profile on a later one, and records the sign-in.
     *
     * @return the local user id, the same for every sign-in of the identity
     */
    public UUID provision(VerifiedProfile profile) {
        return jdbcClient.sql(PROVISION_SQL)
                .param("issuer", profile.issuer())
                .param("subject", profile.subject())
                .param("displayName", profile.displayName())
                .param("email", profile.email())
                .query(UUID.class)
                .single();
    }

    public Optional<UserProfile> findProfile(UUID userId) {
        return jdbcClient.sql("SELECT id, display_name, email FROM users WHERE id = :id")
                .param("id", userId)
                .query(UserProfile.class)
                .optional();
    }
}
