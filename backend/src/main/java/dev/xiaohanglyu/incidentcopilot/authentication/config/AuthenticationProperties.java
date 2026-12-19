package dev.xiaohanglyu.incidentcopilot.authentication.config;

import java.net.URI;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How the backend signs users in through one OIDC provider.
 *
 * <p>Every endpoint is configured explicitly, from the provider's trusted metadata, so
 * startup never contacts the provider. The {@code local} and {@code test} profiles fill
 * in the Keycloak from compose.yaml; any other environment must set them all, or the
 * backend does not start.
 *
 * @param registrationId the routing label in {@code /oauth2/authorization/{id}} and
 *        {@code /login/oauth2/code/{id}}; never part of a user's identity
 * @param issuerUri the provider's issuer, exactly as it appears in the tokens' {@code iss}
 * @param authorizationUri where the browser is sent to sign in
 * @param tokenUri where the backend exchanges the authorization code
 * @param jwkSetUri the signing keys for both the ID token and the access token
 * @param userInfoUri where the backend reads the user's profile
 * @param endSessionUri where the browser is sent to sign out at the provider
 * @param clientId the confidential client registered with the provider
 * @param clientSecret that client's secret; never committed, supplied by the environment
 * @param accessTokenAudience the {@code aud} value the access token must carry
 * @param postLoginUri where the browser lands after a successful sign-in
 * @param signInErrorUri where the browser lands after a failed or cancelled sign-in
 * @param postLogoutRedirectUri where the provider sends the browser after logout; must be
 *        registered with the client. {@code {baseUrl}} expands to this backend's URL.
 */
@Validated
@ConfigurationProperties("incident-copilot.authentication")
public record AuthenticationProperties(
        @NotBlank @Pattern(regexp = "[a-z0-9]+(-[a-z0-9]+)*",
                message = "must be lowercase letters, digits and single hyphens") String registrationId,
        @NotNull @ProviderEndpoint URI issuerUri,
        @NotNull @ProviderEndpoint URI authorizationUri,
        @NotNull @ProviderEndpoint URI tokenUri,
        @NotNull @ProviderEndpoint URI jwkSetUri,
        @NotNull @ProviderEndpoint URI userInfoUri,
        @NotNull @ProviderEndpoint URI endSessionUri,
        @NotBlank String clientId,
        @NotBlank String clientSecret,
        @NotBlank String accessTokenAudience,
        @NotBlank String postLoginUri,
        @NotBlank String signInErrorUri,
        @NotBlank String postLogoutRedirectUri) {

    /** Where a browser starts signing in with the configured provider. */
    public String signInPath() {
        return "/oauth2/authorization/" + registrationId;
    }
}
