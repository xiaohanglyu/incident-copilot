package dev.xiaohanglyu.incidentcopilot.support;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One set of containers for every test that only signs in and out, imported with
 * {@code @ImportTestcontainers(SharedAuthenticationContainers.class)}. They start once
 * per test run and are never stopped by a test; a test that needs an outage brings its
 * own.
 */
public final class SharedAuthenticationContainers {

    @ServiceConnection
    public static final PostgreSQLContainer postgres = AuthenticationContainers.postgres();

    @ServiceConnection(name = "redis")
    public static final GenericContainer<?> redis = AuthenticationContainers.redis();

    public static final KeycloakContainer keycloak = AuthenticationContainers.keycloak();

    private SharedAuthenticationContainers() {
    }

    @DynamicPropertySource
    static void authenticationProperties(DynamicPropertyRegistry registry) {
        AuthenticationContainers.registerAuthenticationProperties(registry, keycloak);
    }
}
