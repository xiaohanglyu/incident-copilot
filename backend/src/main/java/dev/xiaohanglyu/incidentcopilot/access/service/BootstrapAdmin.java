package dev.xiaohanglyu.incidentcopilot.access.service;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.access.config.AccessProperties;
import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccessLock;
import dev.xiaohanglyu.incidentcopilot.authentication.config.AuthenticationProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Grants the first admin, once.
 *
 * <p>Only the configured subject under the configured issuer qualifies; an email or the
 * first user to arrive never does. The grant and the completion record are written in
 * one transaction under {@link AccessLock}, so concurrent sign-ins grant at most once.
 * After completion nothing repeats it: not a changed setting, a restart, or another
 * sign-in. If an active admin already exists, bootstrap only records completion.
 */
@Component
public class BootstrapAdmin {

    static final String INITIALIZATION_NAME = "BOOTSTRAP_ADMIN";

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdmin.class);

    private final JdbcClient jdbcClient;
    private final AccessLock accessLock;
    private final AccessProperties accessProperties;
    private final String configuredIssuer;

    BootstrapAdmin(JdbcClient jdbcClient, AccessLock accessLock, AccessProperties accessProperties,
            AuthenticationProperties authenticationProperties) {
        this.jdbcClient = jdbcClient;
        this.accessLock = accessLock;
        this.accessProperties = accessProperties;
        this.configuredIssuer = authenticationProperties.issuerUri().toString();
    }

    /**
     * Called on every successful sign-in of an active user.
     */
    @Transactional
    public void grantIfEligible(VerifiedProfile profile, UUID userId) {
        if (!isConfiguredIdentity(profile) || isCompleted()) {
            return;
        }
        accessLock.acquire();

        if (isCompleted() || !isActive(userId)) {
            return;
        }

        if (hasActiveAdmin()) {
            log.info("Bootstrap admin skipped: an active admin already exists");
        } else {
            jdbcClient.sql("INSERT INTO user_role (user_id, role_code) VALUES (:userId, 'ADMIN')")
                    .param("userId", userId)
                    .update();
            log.info("Bootstrap admin granted to user {}", userId);
        }
        jdbcClient.sql("INSERT INTO system_initialization (name, completed_at) VALUES (:name, now())")
                .param("name", INITIALIZATION_NAME)
                .update();
    }

    private boolean isConfiguredIdentity(VerifiedProfile profile) {
        return accessProperties.isBootstrapEnabled()
                && configuredIssuer.equals(profile.issuer())
                && accessProperties.bootstrapAdminSubject().equals(profile.subject());
    }

    private boolean isCompleted() {
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM system_initialization WHERE name = :name)")
                .param("name", INITIALIZATION_NAME)
                .query(Boolean.class)
                .single();
    }

    private boolean isActive(UUID userId) {
        return jdbcClient.sql("SELECT status FROM app_user WHERE id = :id")
                .param("id", userId)
                .query(AccountStatus.class)
                .optional()
                .filter(status -> status == AccountStatus.ACTIVE)
                .isPresent();
    }

    private boolean hasActiveAdmin() {
        return jdbcClient.sql("""
                SELECT EXISTS (SELECT 1 FROM user_role r JOIN app_user u ON u.id = r.user_id
                               WHERE r.role_code = 'ADMIN' AND u.status = 'ACTIVE')
                """)
                .query(Boolean.class)
                .single();
    }
}
