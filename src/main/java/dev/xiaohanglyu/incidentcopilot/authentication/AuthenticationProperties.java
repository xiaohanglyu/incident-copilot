package dev.xiaohanglyu.incidentcopilot.authentication;

import java.net.URI;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How the backend signs users in through Keycloak.
 *
 * @param issuerUri the realm's issuer, exactly as it appears in the tokens' {@code iss}
 * @param clientId the confidential client registered in the realm
 * @param clientSecret that client's secret; never committed, supplied by the environment
 * @param accessTokenAudience the {@code aud} value the access token must carry
 * @param postLoginUri where the browser lands after a successful sign-in
 * @param signInErrorUri where the browser lands after a failed or cancelled sign-in
 * @param postLogoutRedirectUri where Keycloak sends the browser after logout; must be
 *        registered with the client. {@code {baseUrl}} expands to this backend's URL.
 */
@Validated
@ConfigurationProperties("incident-copilot.authentication")
public record AuthenticationProperties(
        @NotNull URI issuerUri,
        @NotBlank String clientId,
        String clientSecret,
        @NotBlank String accessTokenAudience,
        @NotBlank String postLoginUri,
        @NotBlank String signInErrorUri,
        @NotBlank String postLogoutRedirectUri) {
}
