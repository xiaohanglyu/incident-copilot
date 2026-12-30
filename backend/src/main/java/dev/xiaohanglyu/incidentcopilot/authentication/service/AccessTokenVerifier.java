package dev.xiaohanglyu.incidentcopilot.authentication.service;

import java.util.List;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Validates the JWT access token returned with a sign-in.
 *
 * <p>Spring Security validates the ID token but treats the access token as opaque. This
 * class adds the checks the sign-in requires: an RS256 signature from the realm's keys,
 * the configured issuer and audience, current validity times, and the same subject as
 * the ID token.
 */
public class AccessTokenVerifier {

    private final NimbusJwtDecoder decoder;

    public AccessTokenVerifier(JWKSource<SecurityContext> signingKeys, String issuer, String audience) {
        this.decoder = NimbusJwtDecoder.withJwkSource(signingKeys).jwsAlgorithm(SignatureAlgorithm.RS256).build();
        JwtClaimValidator<List<String>> audienceValidator = new JwtClaimValidator<>("aud",
                audiences -> audiences != null && audiences.contains(audience));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), audienceValidator));
    }

    /**
     * Checks the access token and that it was issued to the same subject as the ID token.
     *
     * @throws OAuth2AuthenticationException if any check fails, which fails the sign-in
     */
    void verify(String accessToken, String idTokenSubject) {
        Jwt jwt = decode(accessToken);

        if (!jwt.getSubject().equals(idTokenSubject)) {
            throw invalidToken("The access token and the ID token identify different subjects");
        }
    }

    private Jwt decode(String accessToken) {
        try {
            Jwt jwt = decoder.decode(accessToken);

            if (jwt.getSubject() == null) {
                throw invalidToken("The access token has no subject");
            }
            return jwt;
        } catch (JwtException exception) {
            // The exception message describes the failed check, never the token itself.
            throw invalidToken("The access token is invalid: " + exception.getMessage());
        }
    }

    private static OAuth2AuthenticationException invalidToken(String description) {
        return new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, description, null));
    }
}
