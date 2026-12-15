package dev.xiaohanglyu.incidentcopilot.support;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Builds the containers a signed-in test needs: PostgreSQL, Redis, and a Keycloak that
 * imports the same realm as Compose.
 *
 * <p>Redirect URIs are registered as {@code http://localhost:*} because the backend
 * under test listens on a random port.
 */
public final class AuthenticationContainers {

    public static final String REALM = "incident-copilot";
    public static final String CLIENT_SECRET = "test-client-secret";
    public static final String TEST_USERNAME = "alice";
    public static final String TEST_PASSWORD = "test-password";

    private AuthenticationContainers() {
    }

    public static PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17.2");
    }

    public static GenericContainer<?> redis() {
        return new GenericContainer<>("redis:8.4.4").withExposedPorts(6379);
    }

    public static KeycloakContainer keycloak() {
        return new KeycloakContainer("quay.io/keycloak/keycloak:26.8.2")
                .withRealmImportFile("keycloak/incident-copilot-realm.json")
                .withEnv("OIDC_CLIENT_SECRET", CLIENT_SECRET)
                .withEnv("KEYCLOAK_TEST_USER_PASSWORD", TEST_PASSWORD)
                .withEnv("APP_REDIRECT_URI", "http://localhost:*")
                .withEnv("APP_POST_LOGOUT_REDIRECT_URI", "http://localhost:*")
                .withEnv("APP_FRONTEND_REDIRECT_URI", "http://localhost:*")
                .withEnv("APP_FRONTEND_POST_LOGOUT_REDIRECT_URI", "http://localhost:*");
    }

    public static String issuerUri(KeycloakContainer keycloak) {
        return keycloak.getAuthServerUrl() + "/realms/" + REALM;
    }

    /** Points the backend at this Keycloak. */
    public static void registerAuthenticationProperties(DynamicPropertyRegistry registry,
            KeycloakContainer keycloak) {
        registry.add("incident-copilot.authentication.issuer-uri", () -> issuerUri(keycloak));
        registry.add("incident-copilot.authentication.client-secret", () -> CLIENT_SECRET);
    }
}
