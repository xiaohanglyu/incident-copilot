package dev.xiaohanglyu.incidentcopilot.access.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.dto.UserProfile;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Provisioning and profile synchronization against a real PostgreSQL. Every test uses
 * its own subject, so the tests share the table without seeing each other's rows.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class UserRepositoryIT {

    private static final String ISSUER = "https://idp.example.com/realms/incident-copilot";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = PostgresImages.current();

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createsAUserOnFirstSignInWithOneInstantForAllThreeTimestamps() {
        UUID userId = userRepository.provision(profile(newSubject(), "Alice Chen", "alice@example.com")).id();

        Map<String, Object> row = rowOf(userId);
        assertThat(row).containsEntry("display_name", "Alice Chen").containsEntry("email", "alice@example.com");
        assertThat(row.get("updated_at")).isEqualTo(row.get("created_at"));
        assertThat(row.get("last_login_at")).isEqualTo(row.get("created_at"));
    }

    @Test
    void storesAbsentProfileClaimsAsNull() {
        UUID userId = userRepository.provision(profile(newSubject(), null, null)).id();

        assertThat(userRepository.findProfile(userId)).hasValue(new UserProfile(userId, null, null));
    }

    @Test
    void returnsTheSameIdOnEverySignInAndKeepsTheCreationTime() {
        String subject = newSubject();
        UUID firstId = userRepository.provision(profile(subject, "Alice Chen", "alice@example.com")).id();
        Object createdAt = rowOf(firstId).get("created_at");

        UUID secondId = userRepository.provision(profile(subject, "Alice Chen", "alice@example.com")).id();

        assertThat(secondId).isEqualTo(firstId);
        assertThat(rowOf(secondId).get("created_at")).isEqualTo(createdAt);
        assertThat(countRowsFor(subject)).isOne();
    }

    @Test
    void synchronizesAChangedProfileAndAdvancesUpdatedAt() {
        String subject = newSubject();
        UUID userId = userRepository.provision(profile(subject, "Alice Chen", "alice@example.com")).id();
        Instant updatedBefore = updatedAtOf(userId);

        userRepository.provision(profile(subject, "Alice Wong", "alice.wong@example.com"));

        assertThat(userRepository.findProfile(userId))
                .hasValue(new UserProfile(userId, "Alice Wong", "alice.wong@example.com"));
        assertThat(updatedAtOf(userId)).isAfter(updatedBefore);
    }

    @Test
    void recordsTheSignInWithoutTouchingUpdatedAtWhenNothingChanged() {
        String subject = newSubject();
        UUID userId = userRepository.provision(profile(subject, "Alice Chen", "alice@example.com")).id();
        Map<String, Object> before = rowOf(userId);

        userRepository.provision(profile(subject, "Alice Chen", "alice@example.com"));

        Map<String, Object> after = rowOf(userId);
        assertThat(after.get("updated_at")).isEqualTo(before.get("updated_at"));
        assertThat(instantOf(after, "last_login_at")).isAfter(instantOf(before, "last_login_at"));
    }

    @Test
    void keepsStoredValuesForClaimsTheProviderOmitted() {
        String subject = newSubject();
        UUID userId = userRepository.provision(profile(subject, "Alice Chen", "alice@example.com")).id();
        Instant updatedBefore = updatedAtOf(userId);

        userRepository.provision(profile(subject, null, null));

        assertThat(userRepository.findProfile(userId))
                .hasValue(new UserProfile(userId, "Alice Chen", "alice@example.com"));
        assertThat(updatedAtOf(userId)).isEqualTo(updatedBefore);
    }

    @Test
    void keepsTwoSubjectsThatShareAnEmailAsSeparateUsers() {
        UUID first = userRepository.provision(profile(newSubject(), "Alice", "shared@example.com")).id();
        UUID second = userRepository.provision(profile(newSubject(), "Alice too", "shared@example.com")).id();

        assertThat(second).isNotEqualTo(first);
    }

    @Test
    void treatsTheSameSubjectUnderAnotherIssuerAsAnotherIdentity() {
        String subject = newSubject();
        UUID first = userRepository.provision(profile(subject, "Alice", null)).id();

        UUID second = userRepository.provision(
                new VerifiedProfile("https://other-idp.example.com/realms/x", subject, "Alice", null)).id();

        assertThat(second).isNotEqualTo(first);
    }

    @Test
    void resolvesConcurrentFirstSignInsToOneUser() throws Exception {
        String subject = newSubject();
        int signIns = 8;
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UUID>> userIds;
        try (ExecutorService executor = Executors.newFixedThreadPool(signIns)) {
            userIds = java.util.stream.IntStream.range(0, signIns)
                    .mapToObj(attempt -> executor.submit(() -> {
                        start.await();
                        return userRepository.provision(profile(subject, "Alice Chen", "alice@example.com")).id();
                    }))
                    .toList();
            start.countDown();
        }

        List<UUID> distinctIds = userIds.stream().map(UserRepositoryIT::resultOf).distinct().toList();
        assertThat(distinctIds).hasSize(1);
        assertThat(countRowsFor(subject)).isOne();
    }

    @Test
    void findsNoProfileForAnUnknownId() {
        assertThat(userRepository.findProfile(UUID.randomUUID())).isEmpty();
    }

    private static VerifiedProfile profile(String subject, String displayName, String email) {
        return new VerifiedProfile(ISSUER, subject, displayName, email);
    }

    private static String newSubject() {
        return UUID.randomUUID().toString();
    }

    private Map<String, Object> rowOf(UUID userId) {
        return jdbcTemplate.queryForMap(
                "SELECT display_name, email, created_at, updated_at, last_login_at FROM app_user WHERE id = ?", userId);
    }

    private Instant updatedAtOf(UUID userId) {
        return instantOf(rowOf(userId), "updated_at");
    }

    private static Instant instantOf(Map<String, Object> row, String column) {
        return ((Timestamp) row.get(column)).toInstant();
    }

    private int countRowsFor(String subject) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM app_user WHERE subject = ?", Integer.class, subject);
    }

    private static UUID resultOf(Future<UUID> future) {
        try {
            return future.get();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
