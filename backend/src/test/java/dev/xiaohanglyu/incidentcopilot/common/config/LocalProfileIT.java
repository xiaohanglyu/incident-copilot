package dev.xiaohanglyu.incidentcopilot.common.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import dev.xiaohanglyu.incidentcopilot.authentication.config.AuthenticationProperties;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that application-local.yml is loaded when the local profile is active.
 *
 * <p>Runs with "local" alone, not with "test": the test profile turns health details on
 * by itself and would hide a local file that failed to load.
 *
 * <p>The client secret is a credential, so it lives in each developer's .env, not in
 * application-local.yml. A placeholder stands in for it here, so the test checks the
 * committed file and not whether this machine has a .env.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"incident-copilot.authentication.client-secret=placeholder-not-a-secret",
                "incident-copilot.mcp.credential-encryption-key=dGVzdC1rZXktZm9yLW1jcC1jcmVkZW50aWFscy0wMzI="})
@ActiveProfiles("local")
@Testcontainers
class LocalProfileIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = PostgresImages.current();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private AuthenticationProperties authenticationProperties;

    @Autowired
    private ConfigurableEnvironment environment;

    @Test
    void showsHealthDetailsIncludingTheDatabase() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/actuator/health"))
                .timeout(Duration.ofSeconds(20))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"components\"").contains("\"db\"");
    }

    @Test
    void pointsSignInAtTheKeycloakFromCompose() {
        String issuer = "http://localhost:8180/realms/incident-copilot";

        assertThat(authenticationProperties.registrationId()).isEqualTo("keycloak");
        assertThat(authenticationProperties.issuerUri()).hasToString(issuer);
        assertThat(authenticationProperties.authorizationUri()).hasToString(issuer + "/protocol/openid-connect/auth");
        assertThat(authenticationProperties.tokenUri()).hasToString(issuer + "/protocol/openid-connect/token");
        assertThat(authenticationProperties.jwkSetUri()).hasToString(issuer + "/protocol/openid-connect/certs");
        assertThat(authenticationProperties.userInfoUri()).hasToString(issuer + "/protocol/openid-connect/userinfo");
        assertThat(authenticationProperties.endSessionUri()).hasToString(issuer + "/protocol/openid-connect/logout");
    }

    @Test
    void leavesTheFirstAdminToTheEnvironmentLikeEveryOtherProfile() {
        // Checks the committed file itself: a developer's .env may well name an admin.
        PropertySource<?> localFile = environment.getPropertySources().stream()
                .filter(source -> source.getName().contains("application-local.yml"))
                .findFirst()
                .orElseThrow();

        assertThat(localFile.containsProperty("incident-copilot.access.bootstrap-admin-subject")).isFalse();
    }

    @Test
    void logsApplicationCodeAtDebugLevel() {
        boolean isDebugEnabled = LoggerFactory.getLogger("dev.xiaohanglyu.incidentcopilot").isDebugEnabled();

        assertThat(isDebugEnabled).isTrue();
    }
}
