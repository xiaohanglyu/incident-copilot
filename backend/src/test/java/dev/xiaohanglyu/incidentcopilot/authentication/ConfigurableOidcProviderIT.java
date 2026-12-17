package dev.xiaohanglyu.incidentcopilot.authentication;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import dev.xiaohanglyu.incidentcopilot.IncidentCopilotApplication;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider.Identity;
import dev.xiaohanglyu.incidentcopilot.support.FakeOidcProvider.Tampering;
import dev.xiaohanglyu.incidentcopilot.support.SharedSessionContainers;
import dev.xiaohanglyu.incidentcopilot.support.TestBrowser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static dev.xiaohanglyu.incidentcopilot.support.TestBrowser.location;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Signs in through a provider that is not Keycloak, with other endpoint paths and the
 * registration ID {@code enterprise}, configured through settings alone.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ImportTestcontainers(SharedSessionContainers.class)
class ConfigurableOidcProviderIT {

    private static final String REGISTRATION_ID = "enterprise";
    private static final String SIGN_IN_ERROR_URI = "/sign-in-error";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final FakeOidcProvider provider = FakeOidcProvider.start(REGISTRATION_ID);

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void providerProperties(DynamicPropertyRegistry registry) {
        provider.properties().forEach((name, value) -> registry.add(name, () -> value));
    }

    @AfterEach
    void resetProvider() {
        provider.reset();
    }

    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    @Test
    void startsSignInAtTheConfiguredAuthorizationEndpointWithPkce() {
        TestBrowser browser = new TestBrowser(port, REGISTRATION_ID);

        URI authorizationUri = browser.startSignIn();

        assertThat(authorizationUri.toString()).startsWith(provider.authorizationUri() + "?");
        assertThat(queryParameter(authorizationUri, "client_id")).isEqualTo(FakeOidcProvider.CLIENT_ID);
        assertThat(queryParameter(authorizationUri, "code_challenge_method")).isEqualTo("S256");
        assertThat(queryParameter(authorizationUri, "redirect_uri")).isEqualTo(callbackUri(port));
    }

    @Test
    void signsInThroughTheConfiguredCallbackAndReadsTheProfile() {
        TestBrowser browser = new TestBrowser(port, REGISTRATION_ID);
        int userInfoRequestsBefore = provider.userInfoRequests();

        URI callbackUri = browser.approveAtProvider(browser.startSignIn());
        HttpResponse<String> callback = browser.get(callbackUri.toString());
        HttpResponse<String> profile = browser.get("/api/v1/me");

        assertThat(callbackUri.getPath()).isEqualTo("/login/oauth2/code/" + REGISTRATION_ID);
        assertThat(callback.statusCode()).isEqualTo(302);
        assertThat(location(callback)).doesNotContain(SIGN_IN_ERROR_URI);
        assertThat(profile.statusCode()).isEqualTo(200);
        JsonNode body = JSON.readTree(profile.body());
        assertThat(body.get("displayName").asString()).isEqualTo("Alice Chen");
        assertThat(body.get("email").asString()).isEqualTo("alice@example.com");
        assertThat(provider.userInfoRequests()).isEqualTo(userInfoRequestsBefore + 1);
        assertThat(provider.jwkSetRequests()).isPositive();
    }

    @Test
    void returnsTheSameLocalIdOnEverySignIn() {
        String firstId = signInAndReadUserId(port, REGISTRATION_ID);
        String secondId = signInAndReadUserId(port, REGISTRATION_ID);

        assertThat(secondId).isEqualTo(firstId);
    }

    @Test
    void redirectsToTheConfiguredSignInErrorAndSignedOutUris() {
        String signInErrorUri = "https://app.example.test/sign-in-error";
        String postLogoutRedirectUri = "https://app.example.test/signed-out";
        try (ConfigurableApplicationContext instance = startInstance(provider,
                "--AUTH_SIGN_IN_ERROR_URI=" + signInErrorUri,
                "--AUTH_POST_LOGOUT_REDIRECT_URI=" + postLogoutRedirectUri)) {
            int instancePort = portOf(instance);

            provider.tamperWith(Tampering.ID_TOKEN_SIGNED_BY_UNKNOWN_KEY);
            HttpResponse<String> failedCallback = new TestBrowser(instancePort, REGISTRATION_ID).signInWithoutForm();
            provider.reset();
            TestBrowser browser = new TestBrowser(instancePort, REGISTRATION_ID);
            assertThat(browser.signInWithoutForm().statusCode()).isEqualTo(302);
            HttpResponse<String> logout = logOut(browser);

            assertThat(location(failedCallback)).isEqualTo(signInErrorUri);
            assertThat(queryParameter(URI.create(location(logout)), "post_logout_redirect_uri"))
                    .isEqualTo(postLogoutRedirectUri);
        }
    }

    @Test
    void logsOutThroughTheConfiguredEndSessionEndpoint() {
        TestBrowser browser = new TestBrowser(port, REGISTRATION_ID);
        assertThat(browser.signInWithoutForm().statusCode()).isEqualTo(302);

        HttpResponse<String> logout = logOut(browser);

        assertThat(logout.statusCode()).isEqualTo(303);
        URI logoutUri = URI.create(location(logout));
        assertThat(logoutUri.toString()).startsWith(provider.endSessionUri() + "?");
        assertThat(queryParameter(logoutUri, "id_token_hint")).isNotBlank();
        assertThat(queryParameter(logoutUri, "post_logout_redirect_uri"))
                .isEqualTo("http://localhost:" + port + "/signed-out");
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
    }

    @ParameterizedTest
    @EnumSource(value = Tampering.class, mode = EnumSource.Mode.EXCLUDE, names = "NONE")
    void refusesSignInWhenATokenFailsVerification(Tampering tampering) {
        provider.tamperWith(tampering);
        TestBrowser browser = new TestBrowser(port, REGISTRATION_ID);

        HttpResponse<String> callback = browser.signInWithoutForm();

        assertThat(callback.statusCode()).isEqualTo(302);
        assertThat(location(callback)).endsWith(SIGN_IN_ERROR_URI);
        assertThat(browser.get("/api/v1/me").statusCode()).isEqualTo(401);
    }

    @Test
    void givesTheSameSubjectAndEmailUnderAnotherIssuerItsOwnUser() {
        try (FakeOidcProvider otherProvider = FakeOidcProvider.start(REGISTRATION_ID);
                ConfigurableApplicationContext otherInstance = startInstance(otherProvider)) {
            Identity sameIdentity = new Identity("acme-user-1", "Alice Chen", "alice@example.com");
            provider.signInAs(sameIdentity);
            otherProvider.signInAs(sameIdentity);

            String idUnderFirstIssuer = signInAndReadUserId(port, REGISTRATION_ID);
            String idUnderOtherIssuer = signInAndReadUserId(portOf(otherInstance), REGISTRATION_ID);

            assertThat(otherProvider.issuer()).isNotEqualTo(provider.issuer());
            assertThat(idUnderOtherIssuer).isNotEqualTo(idUnderFirstIssuer);
        }
    }

    @Test
    void startsAndKeepsExistingSessionsWhileTheProviderIsUnreachable() {
        FakeOidcProvider unreachableProvider = FakeOidcProvider.start(REGISTRATION_ID);
        TestBrowser browser;
        try (ConfigurableApplicationContext firstInstance = startInstance(unreachableProvider)) {
            browser = new TestBrowser(portOf(firstInstance), REGISTRATION_ID);
            assertThat(browser.signInWithoutForm().statusCode()).isEqualTo(302);
        }
        unreachableProvider.close();

        try (ConfigurableApplicationContext restartedInstance = startInstance(unreachableProvider)) {
            TestBrowser sameSession = new TestBrowser(portOf(restartedInstance), REGISTRATION_ID);
            sameSession.useSessionId(browser.sessionId());

            assertThat(sameSession.get("/actuator/health").statusCode()).isEqualTo(200);
            assertThat(sameSession.get("/api/v1/me").statusCode()).isEqualTo(200);
        }
    }

    private static String signInAndReadUserId(int appPort, String registrationId) {
        TestBrowser browser = new TestBrowser(appPort, registrationId);
        assertThat(location(browser.signInWithoutForm())).doesNotContain(SIGN_IN_ERROR_URI);
        HttpResponse<String> profile = browser.get("/api/v1/me");
        assertThat(profile.statusCode()).isEqualTo(200);
        return JSON.readTree(profile.body()).get("id").asString();
    }

    private static HttpResponse<String> logOut(TestBrowser browser) {
        JsonNode csrf = JSON.readTree(browser.get("/api/v1/csrf").body());
        return browser.postForm("/logout", "", csrf.get("headerName").asString(), csrf.get("token").asString());
    }

    /** Another backend on the same database and Redis, pointed at the given provider. */
    private static ConfigurableApplicationContext startInstance(FakeOidcProvider instanceProvider,
            String... extraArguments) {
        List<String> arguments = new ArrayList<>(List.of("--server.port=0",
                "--spring.datasource.url=" + SharedSessionContainers.postgres.getJdbcUrl(),
                "--spring.datasource.username=" + SharedSessionContainers.postgres.getUsername(),
                "--spring.datasource.password=" + SharedSessionContainers.postgres.getPassword(),
                "--spring.data.redis.host=" + SharedSessionContainers.redis.getHost(),
                "--spring.data.redis.port=" + SharedSessionContainers.redis.getMappedPort(6379),
                "--spring.data.redis.password="));
        arguments.addAll(instanceProvider.arguments());
        arguments.addAll(List.of(extraArguments));
        return new SpringApplicationBuilder(IncidentCopilotApplication.class)
                .profiles("test")
                .run(arguments.toArray(String[]::new));
    }

    private static int portOf(ConfigurableApplicationContext context) {
        return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }

    private static String queryParameter(URI uri, String name) {
        String rawValue = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst(name);
        return rawValue == null ? null : URLDecoder.decode(rawValue, StandardCharsets.UTF_8);
    }

    private static String callbackUri(int appPort) {
        return "http://localhost:" + appPort + "/login/oauth2/code/" + REGISTRATION_ID;
    }
}
