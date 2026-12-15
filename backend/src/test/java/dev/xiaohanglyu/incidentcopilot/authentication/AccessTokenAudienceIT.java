package dev.xiaohanglyu.incidentcopilot.authentication;

import java.net.URI;
import java.net.http.HttpResponse;

import dev.xiaohanglyu.incidentcopilot.support.SharedAuthenticationContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.test.context.ActiveProfiles;

import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_PASSWORD;
import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_USERNAME;
import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.location;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keycloak issues a perfectly valid access token here, but for an audience this backend
 * is not configured to accept, so the sign-in must fail.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "incident-copilot.authentication.access-token-audience=some-other-service")
@ActiveProfiles("test")
@ImportTestcontainers(SharedAuthenticationContainers.class)
class AccessTokenAudienceIT {

    @LocalServerPort
    private int port;

    @Test
    void failsTheSignInWhenTheAccessTokenIsForAnotherAudience() {
        TestBrowser browser = new TestBrowser(port);
        URI callbackUri = browser.authenticateAtKeycloak(browser.startSignIn(), TEST_USERNAME, TEST_PASSWORD);

        HttpResponse<String> callback = browser.get(callbackUri.toString());

        assertThat(location(callback)).endsWith("/sign-in-error.html");
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
    }
}
