package dev.xiaohanglyu.incidentcopilot.authentication.config;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that the provider settings are validated at startup, from the text alone. The
 * hosts under {@code .invalid} never resolve, so a passing case also shows that nothing
 * was contacted.
 */
class AuthenticationPropertiesTest {

    private static final String PREFIX = "incident-copilot.authentication.";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
                    ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void acceptsACompleteHttpsConfigurationWithoutContactingTheProvider() {
        run(validSettings(), context -> {
            assertThat(context).hasNotFailed();
            AuthenticationProperties properties = context.getBean(AuthenticationProperties.class);
            assertThat(properties.registrationId()).isEqualTo("enterprise");
            assertThat(properties.signInPath()).isEqualTo("/oauth2/authorization/enterprise");
            assertThat(properties.jwkSetUri()).hasToString("https://idp.example.invalid/oauth2/v1/keys");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "registration-id", "issuer-uri", "authorization-uri", "token-uri", "jwk-set-uri",
            "user-info-uri", "end-session-uri", "client-id", "client-secret", "access-token-audience" })
    void failsStartupWhenARequiredSettingIsMissing(String setting) {
        Map<String, String> settings = validSettings();
        settings.remove(setting);

        run(settings, context -> assertFailedOn(context, setting));
    }

    @ParameterizedTest
    @ValueSource(strings = { "issuer-uri", "authorization-uri", "token-uri", "jwk-set-uri", "user-info-uri",
            "end-session-uri" })
    void failsStartupWhenAnEndpointIsBlank(String setting) {
        Map<String, String> settings = validSettings();
        settings.put(setting, "");

        run(settings, context -> assertFailedOn(context, setting));
    }

    @ParameterizedTest
    @ValueSource(strings = { "issuer-uri", "authorization-uri", "token-uri", "jwk-set-uri", "user-info-uri",
            "end-session-uri" })
    void failsStartupWhenAnEndpointUsesPlainHttpOnAnotherHost(String setting) {
        Map<String, String> settings = validSettings();
        settings.put(setting, "http://idp.example.invalid/oauth2/v1/endpoint");

        run(settings, context -> assertFailedOn(context, setting));
    }

    @ParameterizedTest
    @ValueSource(strings = { "idp.example.invalid/oauth2/v1/token", "/oauth2/v1/token", "ftp://idp.example.invalid/token",
            "https:///oauth2/v1/token", "https://user:secret@idp.example.invalid/token",
            "https://idp.example.invalid/token#fragment" })
    void failsStartupWhenAnEndpointIsNotAnAbsoluteHttpsUrlWithAHost(String tokenUri) {
        Map<String, String> settings = validSettings();
        settings.put("token-uri", tokenUri);

        run(settings, context -> assertFailedOn(context, "token-uri"));
    }

    @Test
    void failsStartupWhenAnEndpointIsMalformed() {
        Map<String, String> settings = validSettings();
        settings.put("token-uri", "https://idp example invalid/token");

        run(settings, context -> assertFailedOn(context, "token-uri"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "http://localhost:8180/realms/x", "http://127.0.0.1:8180/realms/x",
            "http://[::1]:8180/realms/x", "HTTP://LOCALHOST:8180/realms/x" })
    void acceptsPlainHttpOnlyForALoopbackHost(String issuerUri) {
        Map<String, String> settings = validSettings();
        settings.put("issuer-uri", issuerUri);

        run(settings, context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(strings = { "Enterprise", "enterprise/other", "-enterprise", "enterprise-", "enter--prise",
            "enterprise.html" })
    void failsStartupWhenTheRegistrationIdIsNotASafePathSegment(String registrationId) {
        Map<String, String> settings = validSettings();
        settings.put("registration-id", registrationId);

        run(settings, context -> assertFailedOn(context, "registration-id"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "keycloak", "enterprise", "corp-sso-2" })
    void acceptsARegistrationIdOfLettersDigitsAndHyphens(String registrationId) {
        Map<String, String> settings = validSettings();
        settings.put("registration-id", registrationId);

        run(settings, context -> assertThat(context).hasNotFailed());
    }

    private void run(Map<String, String> settings, Consumer<AssertableApplicationContext> check) {
        String[] pairs = settings.entrySet().stream()
                .map(setting -> PREFIX + setting.getKey() + "=" + setting.getValue())
                .toArray(String[]::new);
        contextRunner.withPropertyValues(pairs).run(check::accept);
    }

    /** The failure names the setting: as a field when validation fails, as a property when binding does. */
    private static void assertFailedOn(AssertableApplicationContext context, String setting) {
        assertThat(context).hasFailed();
        StringWriter stackTrace = new StringWriter();
        context.getStartupFailure().printStackTrace(new PrintWriter(stackTrace));
        assertThat(stackTrace.toString()).containsAnyOf("'" + camelCase(setting) + "'", "'" + PREFIX + setting + "'");
    }

    private static String camelCase(String kebabCase) {
        StringBuilder camel = new StringBuilder();
        boolean isUpper = false;
        for (char character : kebabCase.toCharArray()) {
            if (character == '-') {
                isUpper = true;
                continue;
            }
            camel.append(isUpper ? Character.toUpperCase(character) : character);
            isUpper = false;
        }
        return camel.toString();
    }

    private static Map<String, String> validSettings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("registration-id", "enterprise");
        settings.put("issuer-uri", "https://idp.example.invalid");
        settings.put("authorization-uri", "https://idp.example.invalid/oauth2/v1/authorize");
        settings.put("token-uri", "https://idp.example.invalid/oauth2/v1/token");
        settings.put("jwk-set-uri", "https://idp.example.invalid/oauth2/v1/keys");
        settings.put("user-info-uri", "https://idp.example.invalid/oauth2/v1/userinfo");
        settings.put("end-session-uri", "https://idp.example.invalid/oauth2/v1/logout");
        settings.put("client-id", "copilot-web");
        settings.put("client-secret", "not-a-real-secret");
        settings.put("access-token-audience", "copilot-api");
        settings.put("post-login-uri", "/");
        settings.put("sign-in-error-uri", "/sign-in-error.html");
        settings.put("post-logout-redirect-uri", "{baseUrl}/signed-out.html");
        return settings;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AuthenticationProperties.class)
    static class PropertiesConfiguration {
    }
}
