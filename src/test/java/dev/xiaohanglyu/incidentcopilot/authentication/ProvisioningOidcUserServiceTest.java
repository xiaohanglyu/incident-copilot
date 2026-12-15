package dev.xiaohanglyu.incidentcopilot.authentication;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import dev.xiaohanglyu.incidentcopilot.user.UserRepository;
import dev.xiaohanglyu.incidentcopilot.user.VerifiedProfile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProvisioningOidcUserServiceTest {

    private static final String ISSUER = "https://idp.example.com/realms/incident-copilot";
    private static final String AUDIENCE = "incident-copilot";
    private static final String SUBJECT = "subject-1";

    private static RSAKey signingKey;

    private UserRepository userRepository;
    private ProvisioningOidcUserService userService;

    @BeforeAll
    static void createKey() throws JOSEException {
        signingKey = new RSAKeyGenerator(2048).keyID("realm-key").generate();
    }

    @BeforeEach
    void createService() {
        userRepository = mock(UserRepository.class);
        AccessTokenVerifier verifier = new AccessTokenVerifier(
                new ImmutableJWKSet<>(new JWKSet(signingKey.toPublicJWK())), ISSUER, AUDIENCE);
        // Stands in for Spring's OidcUserService, which would call the userinfo endpoint.
        userService = new ProvisioningOidcUserService(
                request -> new DefaultOidcUser(List.of(new SimpleGrantedAuthority("OIDC_USER")), request.getIdToken()),
                verifier, userRepository);
    }

    @Test
    void returnsASessionUserCarryingTheProvisionedLocalId() throws JOSEException {
        UUID userId = UUID.randomUUID();
        when(userRepository.provision(any())).thenReturn(userId);

        OidcUser user = userService.loadUser(requestFor(idToken(SUBJECT), accessToken(SUBJECT)));

        assertThat(user).isInstanceOfSatisfying(AuthenticatedUser.class,
                authenticatedUser -> assertThat(authenticatedUser.userId()).isEqualTo(userId));
        verify(userRepository).provision(new VerifiedProfile(ISSUER, SUBJECT, "Alice Chen", "alice@example.com"));
    }

    @Test
    void failsTheSignInWithoutProvisioningWhenTheAccessTokenIsForAnotherSubject() throws JOSEException {
        OidcUserRequest request = requestFor(idToken(SUBJECT), accessToken("someone-else"));

        assertSignInFails(request, OAuth2ErrorCodes.INVALID_TOKEN);
        verify(userRepository, never()).provision(any());
    }

    @Test
    void failsTheSignInWhenTheUserCannotBeStored() throws JOSEException {
        when(userRepository.provision(any())).thenThrow(new DataAccessResourceFailureException("database down"));

        assertSignInFails(requestFor(idToken(SUBJECT), accessToken(SUBJECT)), OAuth2ErrorCodes.SERVER_ERROR);
    }

    @Test
    void failsTheSignInWhenTheSubjectIsBlank() throws JOSEException {
        assertSignInFails(requestFor(idToken(" "), accessToken(" ")), OAuth2ErrorCodes.INVALID_TOKEN);
        verify(userRepository, never()).provision(any());
    }

    private void assertSignInFails(OidcUserRequest request, String errorCode) {
        assertThatThrownBy(() -> userService.loadUser(request))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        exception -> assertThat(exception.getError().getErrorCode()).isEqualTo(errorCode));
    }

    private static OidcUserRequest requestFor(OidcIdToken idToken, String accessToken) {
        ClientRegistration registration = ClientRegistration.withRegistrationId("keycloak")
                .clientId(AUDIENCE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri(ISSUER + "/protocol/openid-connect/auth")
                .tokenUri(ISSUER + "/protocol/openid-connect/token")
                .build();
        Instant now = Instant.now();
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, accessToken, now,
                now.plusSeconds(300));
        return new OidcUserRequest(registration, token, idToken);
    }

    private static OidcIdToken idToken(String subject) {
        Instant now = Instant.now();
        return OidcIdToken.withTokenValue("id-token")
                .issuer(ISSUER)
                .subject(subject)
                .audience(List.of(AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("name", "Alice Chen")
                .claim("email", "alice@example.com")
                .build();
    }

    private static String accessToken(String subject) throws JOSEException {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject(subject)
                .audience(AUDIENCE)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .build();
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(signingKey));
        return jwt.serialize();
    }
}
