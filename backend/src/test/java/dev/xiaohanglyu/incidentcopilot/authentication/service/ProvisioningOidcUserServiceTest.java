package dev.xiaohanglyu.incidentcopilot.authentication.service;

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
import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.domain.ProvisionedUser;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.service.AccountSignIn;
import dev.xiaohanglyu.incidentcopilot.access.service.AccountSignIn.AccountDisabledException;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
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

    private AccountSignIn accountSignIn;
    private ProvisioningOidcUserService userService;

    @BeforeAll
    static void createKey() throws JOSEException {
        signingKey = new RSAKeyGenerator(2048).keyID("realm-key").generate();
    }

    @BeforeEach
    void createService() {
        accountSignIn = mock(AccountSignIn.class);
        AccessTokenVerifier verifier = new AccessTokenVerifier(
                new ImmutableJWKSet<>(new JWKSet(signingKey.toPublicJWK())), ISSUER, AUDIENCE);
        // Stands in for Spring's OidcUserService, which would call the userinfo endpoint.
        userService = new ProvisioningOidcUserService(
                request -> new DefaultOidcUser(List.of(new SimpleGrantedAuthority("OIDC_USER")), request.getIdToken()),
                verifier, accountSignIn);
    }

    @Test
    void returnsASessionUserCarryingTheProvisionedLocalId() throws JOSEException {
        UUID userId = UUID.randomUUID();
        when(accountSignIn.signIn(any())).thenReturn(new ProvisionedUser(userId, AccountStatus.ACTIVE, 3L));

        OidcUser user = userService.loadUser(requestFor(idToken(SUBJECT), accessToken(SUBJECT)));

        assertThat(user).isInstanceOfSatisfying(AuthenticatedUser.class, authenticatedUser -> {
            assertThat(authenticatedUser.userId()).isEqualTo(userId);
            assertThat(authenticatedUser.sessionVersion()).isEqualTo(3L);
        });
        verify(accountSignIn).signIn(new VerifiedProfile(ISSUER, SUBJECT, "Alice Chen", "alice@example.com"));
    }

    @Test
    void failsTheSignInWithoutProvisioningWhenTheAccessTokenIsForAnotherSubject() throws JOSEException {
        OidcUserRequest request = requestFor(idToken(SUBJECT), accessToken("someone-else"));

        assertSignInFails(request, OAuth2ErrorCodes.INVALID_TOKEN);
        verify(accountSignIn, never()).signIn(any());
    }

    @Test
    void failsTheSignInWhenTheUserCannotBeStored() throws JOSEException {
        when(accountSignIn.signIn(any())).thenThrow(new DataAccessResourceFailureException("database down"));

        assertSignInFails(requestFor(idToken(SUBJECT), accessToken(SUBJECT)), OAuth2ErrorCodes.SERVER_ERROR);
    }

    @Test
    void refusesTheSignInOfADisabledAccount() throws JOSEException {
        when(accountSignIn.signIn(any())).thenThrow(new AccountDisabledException());

        assertSignInFails(requestFor(idToken(SUBJECT), accessToken(SUBJECT)), OAuth2ErrorCodes.ACCESS_DENIED);
    }

    @Test
    void failsTheSignInWhenTheSubjectIsBlank() throws JOSEException {
        assertSignInFails(requestFor(idToken(" "), accessToken(" ")), OAuth2ErrorCodes.INVALID_TOKEN);
        verify(accountSignIn, never()).signIn(any());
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
