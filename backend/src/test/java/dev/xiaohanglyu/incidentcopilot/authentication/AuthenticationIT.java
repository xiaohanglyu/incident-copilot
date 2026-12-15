package dev.xiaohanglyu.incidentcopilot.authentication;

import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import dev.xiaohanglyu.incidentcopilot.IncidentCopilotApplication;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers;
import dev.xiaohanglyu.incidentcopilot.support.KeycloakUsers;
import dev.xiaohanglyu.incidentcopilot.support.SharedAuthenticationContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_PASSWORD;
import static dev.xiaohanglyu.incidentcopilot.support.AuthenticationContainers.TEST_USERNAME;
import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.encode;
import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.location;
import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.sessionSetCookie;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signs in through a real Keycloak and checks the session, profile, endpoint protection,
 * CSRF, and logout behaviour the backend promises.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedAuthenticationContainers.class)
class AuthenticationIT {

    private static final String SIGN_IN_ERROR_PAGE = "/sign-in-error.html";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @LocalServerPort
    private int port;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private KeycloakUsers keycloakUsers;
    private TestBrowser browser;

    @BeforeEach
    void openBrowser() {
        // Not a field initializer: the containers start with the Spring context, after
        // the test instance exists.
        keycloakUsers = new KeycloakUsers(SharedAuthenticationContainers.keycloak);
        browser = new TestBrowser(port);
    }

    // Sign-in

    @Test
    void startsSignInWithStateNonceAndAnS256CodeChallenge() {
        URI authorizationUri = browser.startSignIn();

        Map<String, List<String>> parameters = UriComponentsBuilder.fromUri(authorizationUri).build()
                .getQueryParams();
        assertThat(authorizationUri.toString())
                .startsWith(AuthenticationContainers.issuerUri(SharedAuthenticationContainers.keycloak)
                        + "/protocol/openid-connect/auth");
        assertThat(parameters).containsKeys("state", "nonce", "code_challenge");
        assertThat(parameters.get("code_challenge_method")).containsExactly("S256");
        assertThat(browser.sessionId()).as("pending sign-in session").isNotNull();
    }

    @Test
    void completesSignInWithANewSessionIdAndRedirectsToTheApplication() {
        URI callbackUri = browser.authenticateAtKeycloak(browser.startSignIn(), TEST_USERNAME, TEST_PASSWORD);
        String pendingSessionId = browser.sessionId();

        HttpResponse<String> callback = browser.get(callbackUri.toString());

        assertThat(callback.statusCode()).isEqualTo(302);
        assertThat(URI.create(location(callback)).getPath()).isEqualTo("/");
        assertThat(browser.sessionId()).isNotNull().isNotEqualTo(pendingSessionId);
        assertThat(meFor(pendingSessionId).statusCode()).as("pending session after sign-in").isEqualTo(401);
    }

    @Test
    void setsTheSessionCookieHttpOnlySameSiteLaxAndSecure() {
        HttpResponse<String> callback = browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        assertThat(sessionSetCookie(callback)).hasValueSatisfying(setCookie -> assertThat(setCookie)
                .contains("HttpOnly").contains("SameSite=Lax").contains("Secure"));
    }

    @Test
    void keepsTokensOutOfTheRedirectAfterSignIn() {
        HttpResponse<String> callback = browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        assertThat(location(callback)).doesNotContain("token").doesNotContain("code=").doesNotContain("#");
    }

    @Test
    void rejectsAReplayedCallback() {
        URI callbackUri = browser.authenticateAtKeycloak(browser.startSignIn(), TEST_USERNAME, TEST_PASSWORD);
        String pendingSessionId = browser.sessionId();
        browser.get(callbackUri.toString());

        TestBrowser attacker = new TestBrowser(port);
        attacker.useSessionId(pendingSessionId);
        HttpResponse<String> replay = attacker.get(callbackUri.toString());

        assertThat(location(replay)).endsWith(SIGN_IN_ERROR_PAGE);
        assertThat(attacker.get("/api/v1/me").statusCode()).isEqualTo(401);
    }

    @Test
    void rejectsACallbackWhoseStateDoesNotMatch() {
        URI callbackUri = browser.authenticateAtKeycloak(browser.startSignIn(), TEST_USERNAME, TEST_PASSWORD);
        String tamperedCallback = UriComponentsBuilder.fromUri(callbackUri)
                .replaceQueryParam("state", "forged-state").build().toUriString();

        HttpResponse<String> callback = browser.get(tamperedCallback);

        assertThat(location(callback)).endsWith(SIGN_IN_ERROR_PAGE);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
    }

    @Test
    void sendsACancelledSignInToTheErrorPageWithoutProviderDetailsAndDiscardsIt() {
        URI authorizationUri = browser.startSignIn();
        String state = UriComponentsBuilder.fromUri(authorizationUri).build().getQueryParams().getFirst("state");

        HttpResponse<String> cancelled = browser.get("/login/oauth2/code/keycloak?error=access_denied"
                + "&error_description=" + encode("User cancelled login") + "&state=" + state);

        assertThat(cancelled.statusCode()).isEqualTo(302);
        assertThat(location(cancelled)).endsWith(SIGN_IN_ERROR_PAGE).doesNotContain("access_denied");
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
        // The pending sign-in is gone, so finishing it at Keycloak now fails too.
        URI lateCallback = browser.authenticateAtKeycloak(authorizationUri, TEST_USERNAME, TEST_PASSWORD);
        assertThat(location(browser.get(lateCallback.toString()))).endsWith(SIGN_IN_ERROR_PAGE);
    }

    @Test
    void servesTheSignInErrorPageWithARetryLink() {
        HttpResponse<String> page = browser.get(SIGN_IN_ERROR_PAGE);

        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).contains("href=\"/oauth2/authorization/keycloak\"");
    }

    // Users and the current-user endpoint

    @Test
    void returnsExactlyTheLocalProfileOfTheSignedInUser() throws Exception {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        HttpResponse<String> me = browser.get("/api/v1/me");

        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(me.headers().firstValue("Content-Type")).hasValue("application/json");
        assertThat(me.headers().firstValue("Cache-Control")).hasValue("no-store");
        Map<String, Object> profile = jsonOf(me);
        assertThat(profile).containsOnlyKeys("id", "displayName", "email");
        assertThat(profile).containsEntry("displayName", "Alice Chen").containsEntry("email", "alice@example.com");
    }

    @Test
    void returnsTheSameUserIdForEverySignInOfTheSameIdentity() throws Exception {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);
        Object firstId = jsonOf(browser.get("/api/v1/me")).get("id");

        TestBrowser otherBrowser = new TestBrowser(port);
        otherBrowser.signIn(TEST_USERNAME, TEST_PASSWORD);

        assertThat(jsonOf(otherBrowser.get("/api/v1/me")).get("id")).isEqualTo(firstId);
    }

    @Test
    void showsAChangedNameAndEmailAfterTheNextSignIn() throws Exception {
        String username = keycloakUsers.create("Bob", "Old", "bob.old@example.com");
        browser.signIn(username, KeycloakUsers.PASSWORD);
        Object userId = jsonOf(browser.get("/api/v1/me")).get("id");
        keycloakUsers.updateProfile(username, "Bob", "New", "bob.new@example.com");

        TestBrowser nextBrowser = new TestBrowser(port);
        nextBrowser.signIn(username, KeycloakUsers.PASSWORD);

        Map<String, Object> profile = jsonOf(nextBrowser.get("/api/v1/me"));
        assertThat(profile).containsEntry("id", userId).containsEntry("displayName", "Bob New")
                .containsEntry("email", "bob.new@example.com");
    }

    @Test
    void keepsTwoIdentitiesThatShareAnEmailAsSeparateUsers() throws Exception {
        String sharedEmail = "shared-" + System.nanoTime() + "@example.com";
        String first = keycloakUsers.create("First", "Person", sharedEmail);
        String second = keycloakUsers.create("Second", "Person", "second-" + sharedEmail);
        browser.signIn(first, KeycloakUsers.PASSWORD);
        TestBrowser secondBrowser = new TestBrowser(port);
        secondBrowser.signIn(second, KeycloakUsers.PASSWORD);
        // Keycloak keeps emails unique within a realm, so the second identity only gets
        // the shared email in our database: through a later profile sync, never a merge.
        keycloakUsers.updateProfile(first, "First", "Person", "first-" + sharedEmail);
        keycloakUsers.updateProfile(second, "Second", "Person", sharedEmail);
        TestBrowser secondAgain = new TestBrowser(port);
        secondAgain.signIn(second, KeycloakUsers.PASSWORD);

        Map<String, Object> firstProfile = jsonOf(browser.get("/api/v1/me"));
        Map<String, Object> secondProfile = jsonOf(secondAgain.get("/api/v1/me"));
        assertThat(secondProfile.get("email")).isEqualTo(sharedEmail);
        assertThat(firstProfile.get("id")).isNotEqualTo(secondProfile.get("id"));
    }

    // Endpoint protection

    @Test
    void answersAnAnonymousApiRequestWith401InTheApiErrorFormat() throws Exception {
        HttpResponse<String> me = browser.get("/api/v1/me");

        assertThat(me.statusCode()).isEqualTo(401);
        assertThat(me.headers().firstValue("Location")).isEmpty();
        assertApiError(me, "UNAUTHENTICATED", "Sign in to continue.");
    }

    @Test
    void ignoresClientSuppliedIdentityHeaders() {
        HttpResponse<String> me = browser.get("/api/v1/me",
                "X-Forwarded-User", TEST_USERNAME,
                "X-Remote-User", TEST_USERNAME,
                "Remote-User", TEST_USERNAME,
                "X-User-Id", "550e8400-e29b-41d4-a716-446655440000",
                "Authorization", "Bearer not-a-session");

        assertThat(me.statusCode()).isEqualTo(401);
    }

    @Test
    void rejectsAnUnknownSessionCookie() {
        assertThat(meFor("not-a-real-session").statusCode()).isEqualTo(401);
    }

    @Test
    void protectsApplicationPathsOutsideTheApiToo() {
        assertThat(browser.get("/").statusCode()).isEqualTo(401);
    }

    @Test
    void keepsTheHealthEndpointOpenToAnonymousCallers() {
        HttpResponse<String> health = browser.get("/actuator/health");

        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"");
    }

    // Session lifetime and sharing

    @Test
    void storesTheSessionInRedisWithAThirtyMinuteIdleLimitByDefault() {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        // The cookie carries the session id Base64-encoded.
        String sessionId = new String(Base64.getDecoder().decode(browser.sessionId()), StandardCharsets.UTF_8);
        Long secondsToLive = redisTemplate.getExpire("spring:session:sessions:" + sessionId);

        assertThat(secondsToLive).isBetween(30L * 60 - 30, 30L * 60);
    }

    @Test
    void acceptsTheSessionOnAnotherInstanceAndRejectsItEverywhereAfterLogout() {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        // A second backend started now is both "another instance" and "after a restart":
        // it shares nothing with the first one except PostgreSQL, Redis, and Keycloak.
        try (ConfigurableApplicationContext otherInstance = startAnotherInstance()) {
            TestBrowser sameBrowserOnOtherInstance = new TestBrowser(portOf(otherInstance));
            sameBrowserOnOtherInstance.useSessionId(browser.sessionId());
            assertThat(sameBrowserOnOtherInstance.get("/api/v1/me").statusCode()).isEqualTo(200);

            browser.postForm("/logout", "_csrf=" + encode(csrfTokenOf(browser)));

            assertThat(sameBrowserOnOtherInstance.get("/api/v1/me").statusCode()).isEqualTo(401);
        }
    }

    // CSRF and logout

    @Test
    void returnsTheCsrfHeaderNameAndTokenToASignedInUser() throws Exception {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        HttpResponse<String> csrf = browser.get("/api/v1/csrf");

        assertThat(csrf.statusCode()).isEqualTo(200);
        assertThat(csrf.headers().firstValue("Cache-Control")).hasValue("no-store");
        Map<String, Object> body = jsonOf(csrf);
        assertThat(body).containsOnlyKeys("headerName", "token").containsEntry("headerName", "X-CSRF-TOKEN");
        assertThat((String) body.get("token")).isNotBlank();
    }

    @Test
    void refusesTheCsrfTokenToAnAnonymousCaller() {
        assertThat(browser.get("/api/v1/csrf").statusCode()).isEqualTo(401);
    }

    @Test
    void refusesLogoutWithoutACsrfTokenAndKeepsTheSession() throws Exception {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        HttpResponse<String> logout = browser.postForm("/logout", "");

        assertThat(logout.statusCode()).isEqualTo(403);
        assertApiError(logout, "FORBIDDEN", "The request was refused.");
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
    }

    @Test
    void refusesLogoutWithAnInvalidCsrfToken() {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);

        HttpResponse<String> logout = browser.postForm("/logout", "", "X-CSRF-TOKEN", "forged-token");

        assertThat(logout.statusCode()).isEqualTo(403);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(200);
    }

    @Test
    void answersAnAnonymousLogoutWith401() {
        assertThat(browser.postForm("/logout", "").statusCode()).isEqualTo(401);
    }

    @Test
    void logsOutWithTheCsrfHeaderClearsTheCookieAndSendsTheBrowserToKeycloak() {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);
        String sessionId = browser.sessionId();

        HttpResponse<String> logout = browser.postForm("/logout", "", "X-CSRF-TOKEN", csrfTokenOf(browser));

        assertThat(logout.statusCode()).isEqualTo(303);
        URI keycloakLogout = URI.create(location(logout));
        assertThat(keycloakLogout.toString()).startsWith(
                AuthenticationContainers.issuerUri(SharedAuthenticationContainers.keycloak)
                        + "/protocol/openid-connect/logout");
        Map<String, List<String>> parameters = UriComponentsBuilder.fromUri(keycloakLogout).build()
                .getQueryParams();
        assertThat(parameters).containsKeys("id_token_hint", "post_logout_redirect_uri");
        assertThat(sessionSetCookie(logout)).hasValueSatisfying(setCookie -> assertThat(setCookie)
                .startsWith(TestBrowser.SESSION_COOKIE + "=;").contains("Max-Age=0"));
        assertThat(meFor(sessionId).statusCode()).isEqualTo(401);
    }

    @Test
    void logsOutWithTheCsrfTokenAsAFormParameter() {
        browser.signIn(TEST_USERNAME, TEST_PASSWORD);
        String sessionId = browser.sessionId();

        HttpResponse<String> logout = browser.postForm("/logout", "_csrf=" + encode(csrfTokenOf(browser)));

        assertThat(logout.statusCode()).isEqualTo(303);
        assertThat(meFor(sessionId).statusCode()).isEqualTo(401);
    }

    // Logs

    @Test
    void keepsCredentialsCodesAndSessionIdsOutOfTheLogs() {
        ListAppender<ILoggingEvent> logs = captureLogs();
        try {
            URI callbackUri = browser.authenticateAtKeycloak(browser.startSignIn(), TEST_USERNAME, TEST_PASSWORD);
            String code = UriComponentsBuilder.fromUri(callbackUri).build().getQueryParams().getFirst("code");
            browser.get(callbackUri.toString());
            String sessionId = browser.sessionId();
            browser.get("/api/v1/me");
            browser.postForm("/logout", "_csrf=" + encode(csrfTokenOf(browser)));

            List<String> ourLogLines = logs.list.stream()
                    // Keycloak's own container output, relayed by Testcontainers, is not ours.
                    .filter(event -> !event.getLoggerName().startsWith("tc."))
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertThat(ourLogLines).noneMatch(line -> line.contains(code) || line.contains(sessionId)
                    || line.contains(TEST_PASSWORD) || line.contains(AuthenticationContainers.CLIENT_SECRET));
        } finally {
            rootLogger().detachAppender(logs);
        }
    }

    private HttpResponse<String> meFor(String sessionId) {
        TestBrowser other = new TestBrowser(port);
        other.useSessionId(sessionId);
        return other.get("/api/v1/me");
    }

    private static String csrfTokenOf(TestBrowser browser) {
        try {
            return (String) jsonOf(browser.get("/api/v1/csrf")).get("token");
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void assertApiError(HttpResponse<String> response, String code, String message)
            throws Exception {
        Map<String, Object> body = jsonOf(response);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json");
        assertThat(body).containsEntry("code", code).containsEntry("message", message);
        assertThat(body.get("requestId")).isEqualTo(response.headers().firstValue(RequestId.HEADER).orElseThrow());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> jsonOf(HttpResponse<String> response) throws Exception {
        return JSON.readValue(response.body(), Map.class);
    }

    private static ConfigurableApplicationContext startAnotherInstance() {
        var postgres = SharedAuthenticationContainers.postgres;
        var redis = SharedAuthenticationContainers.redis;
        var keycloak = SharedAuthenticationContainers.keycloak;
        // Command-line arguments, because they outrank application.yml; builder
        // properties are only defaults and would lose to its ${...} placeholders.
        return new SpringApplicationBuilder(IncidentCopilotApplication.class)
                .profiles("test")
                .run("--server.port=0",
                        "--spring.datasource.url=" + postgres.getJdbcUrl(),
                        "--spring.datasource.username=" + postgres.getUsername(),
                        "--spring.datasource.password=" + postgres.getPassword(),
                        "--spring.data.redis.host=" + redis.getHost(),
                        "--spring.data.redis.port=" + redis.getMappedPort(6379),
                        "--spring.data.redis.password=",
                        "--incident-copilot.authentication.issuer-uri=" + AuthenticationContainers.issuerUri(keycloak),
                        "--incident-copilot.authentication.client-secret=" + AuthenticationContainers.CLIENT_SECRET);
    }

    private static int portOf(ConfigurableApplicationContext context) {
        return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }

    private static ListAppender<ILoggingEvent> captureLogs() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        rootLogger().addAppender(appender);
        return appender;
    }

    private static Logger rootLogger() {
        return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    }
}
