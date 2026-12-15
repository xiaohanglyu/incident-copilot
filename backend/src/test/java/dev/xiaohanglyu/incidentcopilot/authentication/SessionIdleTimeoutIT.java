package dev.xiaohanglyu.incidentcopilot.authentication;

import java.time.Duration;

import dev.xiaohanglyu.incidentcopilot.support.SharedAuthenticationContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.test.context.ActiveProfiles;

import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_PASSWORD;
import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_USERNAME;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The idle limit, overridden to a few seconds so the test can wait it out. The same
 * override proves the setting takes effect; the 30-minute default is checked in
 * {@link AuthenticationIT}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.session.timeout=4s")
@ActiveProfiles("test")
@ImportTestcontainers(SharedAuthenticationContainers.class)
class SessionIdleTimeoutIT {

    private static final Duration JUST_UNDER_THE_LIMIT = Duration.ofMillis(2500);
    private static final Duration PAST_THE_LIMIT = Duration.ofMillis(5500);

    @LocalServerPort
    private int port;

    @Test
    void keepsAnActiveSessionAliveAndEndsAnIdleOne() throws InterruptedException {
        TestBrowser browser = new TestBrowser(port);
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        // Each request lands before the limit measured from the previous one, but the
        // last lands after the limit measured from sign-in: only a reset keeps it alive.
        Thread.sleep(JUST_UNDER_THE_LIMIT);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
        Thread.sleep(JUST_UNDER_THE_LIMIT);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);

        Thread.sleep(PAST_THE_LIMIT);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
    }
}
