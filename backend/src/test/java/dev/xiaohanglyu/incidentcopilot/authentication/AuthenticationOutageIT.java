package dev.xiaohanglyu.incidentcopilot.authentication;

import java.net.URI;
import java.net.http.HttpResponse;
import java.util.Map;

import dasniko.testcontainers.keycloak.KeycloakContainer;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers;
import dev.xiaohanglyu.incidentcopilot.support.KeycloakUsers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_PASSWORD;
import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_USERNAME;
import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.encode;
import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.location;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * What sign-in and existing sessions do when a dependency fails.
 *
 * <p>The class owns its containers because it breaks them. The tests are ordered: the
 * last one stops Keycloak for good, and the context it leaves behind is discarded.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AuthenticationOutageIT {

    @ServiceConnection
    static final PostgreSQLContainer postgres = AuthenticationContainers.postgres();

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = AuthenticationContainers.redis();

    static final KeycloakContainer keycloak = AuthenticationContainers.keycloak();

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void authenticationProperties(DynamicPropertyRegistry registry) {
        AuthenticationContainers.registerAuthenticationProperties(registry, keycloak);
    }

    @Test
    @Order(1)
    void grantsNoSessionWhenTheUserCannotBeProvisioned() {
        TestBrowser browser = new TestBrowser(port);
        URI callbackUri = browser.authenticateAtKeycloak(browser.startSignIn(), TEST_USERNAME, TEST_PASSWORD);
        jdbcTemplate.execute("ALTER TABLE app_user RENAME TO app_user_unavailable");
        try {
            HttpResponse<String> callback = browser.get(callbackUri.toString());

            assertThat(location(callback)).endsWith("/sign-in-error.html");
        } finally {
            jdbcTemplate.execute("ALTER TABLE app_user_unavailable RENAME TO app_user");
        }
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
    }

    @Test
    @Order(2)
    void answers503WhileRedisIsDownAndRecoversAfterwards() throws Exception {
        TestBrowser browser = new TestBrowser(port);
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);
        String csrfToken = (String) jsonOf(browser.get("/api/v1/csrf")).get("token");

        pause(redis);
        try {
            HttpResponse<String> me = browser.get("/api/v1/me");
            assertThat(me.statusCode()).isEqualTo(503);
            Map<String, Object> error = jsonOf(me);
            assertThat(error).containsEntry("code", "AUTHENTICATION_UNAVAILABLE");
            assertThat(error.get("requestId")).isEqualTo(me.headers().firstValue(RequestId.HEADER).orElseThrow());

            // The session cannot be removed, so logout must not claim it was.
            assertThat(browser.postForm("/logout", "_csrf=" + encode(csrfToken)).statusCode()).isEqualTo(503);

            // Requests that need no session are unaffected, and health keeps the 001 contract.
            assertThat(new TestBrowser(port).get("/api/v1/me").statusCode()).isEqualTo(401);
            assertThat(new TestBrowser(port).get("/actuator/health").statusCode()).isEqualTo(200);
        } finally {
            unpause(redis);
        }
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
    }

    @Test
    @Order(3)
    void keepsTheSessionThroughAccessTokenExpiryAndAKeycloakOutage() throws InterruptedException {
        new KeycloakUsers(keycloak).setAccessTokenLifespanSeconds(1);
        TestBrowser browser = new TestBrowser(port);
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        Thread.sleep(2000);
        assertThat(browser.get("/api/v1/me").statusCode()).as("after the access token expired").isEqualTo(200);

        keycloak.stop();
        assertThat(browser.get("/api/v1/me").statusCode()).as("while Keycloak is down").isEqualTo(200);
    }

    private static void pause(GenericContainer<?> container) {
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    private static void unpause(GenericContainer<?> container) {
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> jsonOf(HttpResponse<String> response) throws Exception {
        return JSON.readValue(response.body(), Map.class);
    }
}
