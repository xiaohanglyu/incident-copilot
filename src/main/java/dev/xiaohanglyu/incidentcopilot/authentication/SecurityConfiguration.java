package dev.xiaohanglyu.incidentcopilot.authentication;

import java.net.MalformedURLException;
import java.net.URI;
import java.util.Map;

import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import dev.xiaohanglyu.incidentcopilot.platform.web.ApiErrorWriter;
import dev.xiaohanglyu.incidentcopilot.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.oidc.web.logout.OidcClientInitiatedLogoutSuccessHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.session.web.http.SessionRepositoryFilter;

/**
 * Signs users in through Keycloak and protects every other endpoint.
 *
 * <p>The browser only ever holds the opaque session cookie. Tokens stay in the Redis
 * session, sign-in state lives there too, and every API failure answers with the API
 * error body rather than a redirect.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    static final String REGISTRATION_ID = "keycloak";
    static final String SIGN_IN_PATH = "/oauth2/authorization/" + REGISTRATION_ID;

    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthenticationProperties properties,
            ClientRegistrationRepository clientRegistrationRepository, UserRepository userRepository,
            ApiErrorWriter apiErrorWriter) throws Exception {
        SecurityErrorResponder errorResponder = new SecurityErrorResponder(apiErrorWriter,
                SecurityContextHolder.getContextHolderStrategy());
        ProvisioningOidcUserService userService = new ProvisioningOidcUserService(new OidcUserService(),
                accessTokenVerifier(properties), userRepository);

        http.authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/sign-in-error.html", "/signed-out.html")
                        .permitAll()
                        // Where the container forwards an unhandled failure; without this an
                        // anonymous request's 500 would turn into a 401.
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(login -> login
                        // Also stops Spring from generating its own login page.
                        .loginPage(SIGN_IN_PATH)
                        // Keeps the tokens in the session, so they go when the session goes.
                        .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(userService))
                        .defaultSuccessUrl(properties.postLoginUri(), true)
                        .failureHandler(signInFailureHandler(properties)))
                .logout(logout -> logout
                        .logoutSuccessHandler(keycloakLogoutHandler(clientRegistrationRepository, properties)))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(errorResponder)
                        .accessDeniedHandler(errorResponder))
                // An anonymous API call must not create a session just to remember itself.
                .requestCache(cache -> cache.requestCache(new NullRequestCache()));
        return http.build();
    }

    /**
     * The Keycloak client, built from its well-known endpoint paths rather than by
     * discovery, so the backend starts, and existing sessions keep working, while
     * Keycloak is down.
     */
    @Bean
    ClientRegistrationRepository clientRegistrationRepository(AuthenticationProperties properties) {
        String issuer = properties.issuerUri().toString();
        String endpoints = issuer + "/protocol/openid-connect";
        ClientRegistration registration = ClientRegistration.withRegistrationId(REGISTRATION_ID)
                .clientName("Keycloak")
                .clientId(properties.clientId())
                .clientSecret(properties.clientSecret() == null ? "" : properties.clientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile", "email")
                .issuerUri(issuer)
                .authorizationUri(endpoints + "/auth")
                .tokenUri(endpoints + "/token")
                .jwkSetUri(endpoints + "/certs")
                .userInfoUri(endpoints + "/userinfo")
                .userNameAttributeName(IdTokenClaimNames.SUB)
                .providerConfigurationMetadata(Map.of("end_session_endpoint", endpoints + "/logout"))
                .build();
        return new InMemoryClientRegistrationRepository(registration);
    }

    /** Sits outside Spring Session's filter so it sees the session store fail. */
    @Bean
    FilterRegistrationBean<SessionStoreFailureFilter> sessionStoreFailureFilter(ApiErrorWriter apiErrorWriter) {
        FilterRegistrationBean<SessionStoreFailureFilter> registration = new FilterRegistrationBean<>(
                new SessionStoreFailureFilter(apiErrorWriter));
        registration.setOrder(SessionRepositoryFilter.DEFAULT_ORDER - 1);
        return registration;
    }

    private static AccessTokenVerifier accessTokenVerifier(AuthenticationProperties properties)
            throws MalformedURLException {
        URI jwkSetUri = URI.create(properties.issuerUri() + "/protocol/openid-connect/certs");
        return new AccessTokenVerifier(JWKSourceBuilder.create(jwkSetUri.toURL()).build(),
                properties.issuerUri().toString(), properties.accessTokenAudience());
    }

    /**
     * Sends a failed or cancelled sign-in to the error page. The reason goes to the log,
     * never into the redirect.
     */
    private static AuthenticationFailureHandler signInFailureHandler(AuthenticationProperties properties) {
        DefaultRedirectStrategy redirectStrategy = new DefaultRedirectStrategy();
        return (request, response, exception) -> {
            // Error codes and descriptions name the failed check, never a token or code value.
            String reason = exception instanceof OAuth2AuthenticationException oauth2Exception
                    ? oauth2Exception.getError().getErrorCode() + " " + oauth2Exception.getError().getDescription()
                    : exception.getClass().getSimpleName();
            log.info("Sign-in failed: {}", reason);
            redirectStrategy.sendRedirect(request, response, properties.signInErrorUri());
        };
    }

    /**
     * Sends the browser to Keycloak's logout once the local session is already gone, so
     * the local logout holds whether or not the browser ever reaches Keycloak.
     */
    private static OidcClientInitiatedLogoutSuccessHandler keycloakLogoutHandler(
            ClientRegistrationRepository clientRegistrationRepository, AuthenticationProperties properties) {
        OidcClientInitiatedLogoutSuccessHandler handler = new OidcClientInitiatedLogoutSuccessHandler(
                clientRegistrationRepository);
        handler.setPostLogoutRedirectUri(properties.postLogoutRedirectUri());
        DefaultRedirectStrategy redirectStrategy = new DefaultRedirectStrategy();
        redirectStrategy.setStatusCode(HttpStatus.SEE_OTHER);
        handler.setRedirectStrategy(redirectStrategy);
        return handler;
    }
}
