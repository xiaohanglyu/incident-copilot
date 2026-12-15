package dev.xiaohanglyu.incidentcopilot.support;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The PostgreSQL and Redis every signed-in test shares, imported with
 * {@code @ImportTestcontainers(SharedSessionContainers.class)} by a test that brings its
 * own identity provider. {@link SharedAuthenticationContainers} adds Keycloak to the
 * same two.
 */
public final class SharedSessionContainers {

    @ServiceConnection
    public static final PostgreSQLContainer postgres = AuthenticationContainers.postgres();

    @ServiceConnection(name = "redis")
    public static final GenericContainer<?> redis = AuthenticationContainers.redis();

    private SharedSessionContainers() {
    }
}
