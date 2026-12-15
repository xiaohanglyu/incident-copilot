package dev.xiaohanglyu.incidentcopilot.authentication.service;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessTokenVerifierTest {

    private static final String ISSUER = "https://idp.example.com/realms/incident-copilot";
    private static final String AUDIENCE = "incident-copilot";
    private static final String SUBJECT = "subject-1";

    private static RSAKey signingKey;
    private static RSAKey unknownKeyWithTheSameId;
    private static AccessTokenVerifier verifier;

    @BeforeAll
    static void createKeys() throws JOSEException {
        signingKey = new RSAKeyGenerator(2048).keyID("realm-key").generate();
        unknownKeyWithTheSameId = new RSAKeyGenerator(2048).keyID("realm-key").generate();
        verifier = new AccessTokenVerifier(new ImmutableJWKSet<>(new JWKSet(signingKey.toPublicJWK())), ISSUER,
                AUDIENCE);
    }

    @Test
    void acceptsAValidTokenForTheIdTokenSubject() throws JOSEException {
        String token = sign(signingKey, validClaims().build());

        assertThatCode(() -> verifier.verify(token, SUBJECT)).doesNotThrowAnyException();
    }

    @Test
    void acceptsATokenThatNamesOtherAudiencesAlongsideOurs() throws JOSEException {
        String token = sign(signingKey, validClaims().audience(List.of("account", AUDIENCE)).build());

        assertThatCode(() -> verifier.verify(token, SUBJECT)).doesNotThrowAnyException();
    }

    @Test
    void rejectsATokenForAnotherSubject() throws JOSEException {
        String token = sign(signingKey, validClaims().build());

        assertInvalid(token, "another-subject");
    }

    @Test
    void rejectsATokenWithoutASubject() throws JOSEException {
        String token = sign(signingKey, validClaims().subject(null).build());

        assertInvalid(token, SUBJECT);
    }

    @Test
    void rejectsATokenSignedWithAKeyTheRealmDoesNotPublish() throws JOSEException {
        String token = sign(unknownKeyWithTheSameId, validClaims().build());

        assertInvalid(token, SUBJECT);
    }

    @Test
    void rejectsATokenSignedWithADisallowedAlgorithm() throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), validClaims().build());
        jwt.sign(new MACSigner("a-shared-secret-that-is-at-least-256-bits-long!!".getBytes()));

        assertInvalid(jwt.serialize(), SUBJECT);
    }

    @Test
    void rejectsATokenFromAnotherIssuer() throws JOSEException {
        String token = sign(signingKey, validClaims().issuer("https://idp.example.com/realms/other").build());

        assertInvalid(token, SUBJECT);
    }

    @Test
    void rejectsATokenForAnotherAudience() throws JOSEException {
        String token = sign(signingKey, validClaims().audience("account").build());

        assertInvalid(token, SUBJECT);
    }

    @Test
    void rejectsATokenWithoutAnAudience() throws JOSEException {
        String token = sign(signingKey, validClaims().audience((String) null).build());

        assertInvalid(token, SUBJECT);
    }

    @Test
    void rejectsAnExpiredToken() throws JOSEException {
        // Beyond the 60-second clock skew the validator allows.
        Instant expiredAt = Instant.now().minusSeconds(120);
        String token = sign(signingKey, validClaims()
                .issueTime(Date.from(expiredAt.minusSeconds(300)))
                .expirationTime(Date.from(expiredAt)).build());

        assertInvalid(token, SUBJECT);
    }

    @Test
    void rejectsATokenThatIsNotYetValid() throws JOSEException {
        String token = sign(signingKey, validClaims().notBeforeTime(Date.from(Instant.now().plusSeconds(300))).build());

        assertInvalid(token, SUBJECT);
    }

    @Test
    void rejectsSomethingThatIsNotAJwt() {
        assertInvalid("not-a-jwt", SUBJECT);
    }

    private static JWTClaimsSet.Builder validClaims() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .subject(SUBJECT)
                .audience(AUDIENCE)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)));
    }

    private static String sign(RSAKey key, JWTClaimsSet claims) throws JOSEException {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static void assertInvalid(String token, String idTokenSubject) {
        assertThatThrownBy(() -> verifier.verify(token, idTokenSubject))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class, exception -> org.assertj.core.api.Assertions
                        .assertThat(exception.getError().getErrorCode()).isEqualTo(OAuth2ErrorCodes.INVALID_TOKEN));
    }
}
