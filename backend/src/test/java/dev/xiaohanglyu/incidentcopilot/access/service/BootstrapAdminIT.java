package dev.xiaohanglyu.incidentcopilot.access.service;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import dev.xiaohanglyu.incidentcopilot.access.config.AccessProperties;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.repository.AccessLock;
import dev.xiaohanglyu.incidentcopilot.access.service.AccountSignIn.AccountDisabledException;
import dev.xiaohanglyu.incidentcopilot.authentication.config.AuthenticationProperties;
import org.junit.jupiter.api.BeforeEach;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The first admin: granted once, only to the configured subject under the configured
 * issuer, never repeated. The database belongs to this test, because bootstrap state is
 * global.
 */
@SpringBootTest(properties = "incident-copilot.access.bootstrap-admin-subject=" + BootstrapAdminIT.BOOTSTRAP_SUBJECT)
@ActiveProfiles("test")
@Testcontainers
class BootstrapAdminIT {

    static final String BOOTSTRAP_SUBJECT = "bootstrap-subject";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = PostgresImages.current();

    @Autowired
    private AccountSignIn accountSignIn;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private AccessLock accessLock;

    @Autowired
    private AuthenticationProperties authenticationProperties;

    private String issuer;

    @BeforeEach
    void startFromAnEmptyDatabase() {
        jdbcClient.sql("DELETE FROM project_user_role").update();
        jdbcClient.sql("DELETE FROM project").update();
        jdbcClient.sql("DELETE FROM user_role").update();
        jdbcClient.sql("DELETE FROM system_initialization").update();
        jdbcClient.sql("DELETE FROM app_user").update();
        issuer = authenticationProperties.issuerUri().toString();
    }

    @Test
    void grantsAdminToTheConfiguredSubjectAndRecordsCompletion() {
        UUID userId = accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT, "alice@example.com")).id();

        assertThat(adminIds()).containsExactly(userId);
        assertThat(isCompleted()).isTrue();
    }

    @Test
    void grantsExactlyOneAdminForConcurrentMatchingSignIns() throws Exception {
        int signIns = 8;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UUID>> signInFutures;
        try (ExecutorService executor = Executors.newFixedThreadPool(signIns)) {
            signInFutures = IntStream.range(0, signIns)
                    .mapToObj(attempt -> executor.submit(() -> {
                        start.await();
                        return accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT, "alice@example.com")).id();
                    }))
                    .toList();
            start.countDown();
        }

        assertThat(signInFutures.stream().map(BootstrapAdminIT::resultOf).distinct()).hasSize(1);
        assertThat(adminIds()).hasSize(1);
        assertThat(jdbcClient.sql("SELECT count(*) FROM system_initialization").query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    void grantsNothingToAnyOtherIdentity() {
        accountSignIn.signIn(profile(issuer, "first-to-arrive", "first@example.com"));
        accountSignIn.signIn(profile(issuer, "someone-else", "bootstrap@example.com"));
        accountSignIn.signIn(profile("https://other-idp.example.com", BOOTSTRAP_SUBJECT, "alice@example.com"));
        accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT.toUpperCase(), "alice@example.com"));

        assertThat(adminIds()).isEmpty();
        assertThat(isCompleted()).isFalse();
    }

    @Test
    void grantsNothingWhenNoSubjectIsConfigured() {
        UUID userId = accountSignIn.signIn(profile(issuer, "anyone", null)).id();
        BootstrapAdmin unconfigured = new BootstrapAdmin(jdbcClient, accessLock, new AccessProperties(""),
                authenticationProperties);

        unconfigured.grantIfEligible(profile(issuer, "anyone", null), userId);

        assertThat(adminIds()).isEmpty();
        assertThat(isCompleted()).isFalse();
    }

    @Test
    void neverGrantsAgainOnceARevokedAdminSignsIn() {
        UUID userId = accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT, null)).id();
        // Another admin revokes it.
        jdbcClient.sql("DELETE FROM user_role WHERE user_id = :id").param("id", userId).update();

        accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT, null));

        assertThat(adminIds()).isEmpty();
    }

    @Test
    void onlyRecordsCompletionWhenAnActiveAdminAlreadyExists() {
        UUID existingAdmin = accountSignIn.signIn(profile(issuer, "existing-admin", null)).id();
        jdbcClient.sql("INSERT INTO user_role (user_id, role_code) VALUES (:id, 'ADMIN')").param("id", existingAdmin)
                .update();

        accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT, null));
        jdbcClient.sql("DELETE FROM user_role").update();
        accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT, null));

        assertThat(adminIds()).isEmpty();
        assertThat(isCompleted()).isTrue();
    }

    @Test
    void neverBootstrapsADisabledAccount() {
        UUID userId = accountSignIn.signIn(profile(issuer, "disabler", null)).id();
        UUID target = jdbcClient.sql("""
                INSERT INTO app_user (issuer, subject, status, disabled_at, disabled_by, created_at, updated_at, last_login_at)
                VALUES (:issuer, :subject, 'DISABLED', now(), :by, now(), now(), now())
                RETURNING id
                """).param("issuer", issuer).param("subject", BOOTSTRAP_SUBJECT).param("by", userId)
                .query(UUID.class).single();

        assertThatThrownBy(() -> accountSignIn.signIn(profile(issuer, BOOTSTRAP_SUBJECT, null)))
                .isInstanceOf(AccountDisabledException.class);
        assertThat(adminIds()).doesNotContain(target).isEmpty();
        assertThat(isCompleted()).isFalse();
    }

    private List<UUID> adminIds() {
        return jdbcClient.sql("SELECT user_id FROM user_role WHERE role_code = 'ADMIN'").query(UUID.class).list();
    }

    private boolean isCompleted() {
        return jdbcClient.sql("SELECT EXISTS (SELECT 1 FROM system_initialization WHERE name = 'BOOTSTRAP_ADMIN')")
                .query(Boolean.class).single();
    }

    private static VerifiedProfile profile(String issuer, String subject, String email) {
        return new VerifiedProfile(issuer, subject, "Test User", email);
    }

    private static UUID resultOf(Future<UUID> future) {
        try {
            return future.get();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
