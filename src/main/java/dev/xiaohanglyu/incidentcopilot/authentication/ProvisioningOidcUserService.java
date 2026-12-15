package dev.xiaohanglyu.incidentcopilot.authentication;

import java.util.UUID;

import dev.xiaohanglyu.incidentcopilot.user.UserRepository;
import dev.xiaohanglyu.incidentcopilot.user.VerifiedProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Turns a validated OIDC sign-in into a local user.
 *
 * <p>Spring Security calls this after it has validated the ID token and its nonce, and
 * before it creates the authenticated session. That order is what lets a failed check or
 * a failed database write end the sign-in with no session at all.
 */
class ProvisioningOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private static final Logger log = LoggerFactory.getLogger(ProvisioningOidcUserService.class);

    private final OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService;
    private final AccessTokenVerifier accessTokenVerifier;
    private final UserRepository userRepository;

    ProvisioningOidcUserService(OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService,
            AccessTokenVerifier accessTokenVerifier, UserRepository userRepository) {
        this.oidcUserService = oidcUserService;
        this.accessTokenVerifier = accessTokenVerifier;
        this.userRepository = userRepository;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) {
        OidcIdToken idToken = userRequest.getIdToken();
        accessTokenVerifier.verify(userRequest.getAccessToken().getTokenValue(), idToken.getSubject());

        OidcUser oidcUser = oidcUserService.loadUser(userRequest);
        UUID userId = provision(oidcUser);
        return new AuthenticatedUser(userId, oidcUser.getAuthorities(), oidcUser.getIdToken(),
                oidcUser.getUserInfo());
    }

    private UUID provision(OidcUser oidcUser) {
        try {
            // Identity comes from the validated ID token. The profile claims may also come
            // from the userinfo response, which Spring checks against the same subject.
            OidcIdToken idToken = oidcUser.getIdToken();
            String issuer = idToken.getIssuer() == null ? null : idToken.getIssuer().toString();
            return userRepository.provision(
                    new VerifiedProfile(issuer, idToken.getSubject(), oidcUser.getFullName(), oidcUser.getEmail()));
        } catch (IllegalArgumentException exception) {
            throw signInFailed(OAuth2ErrorCodes.INVALID_TOKEN, "The ID token lacks an issuer or subject");
        } catch (DataAccessException exception) {
            log.error("Could not provision the local user; the sign-in fails", exception);
            throw signInFailed(OAuth2ErrorCodes.SERVER_ERROR, "The local user could not be provisioned");
        }
    }

    private static OAuth2AuthenticationException signInFailed(String errorCode, String description) {
        return new OAuth2AuthenticationException(new OAuth2Error(errorCode, description, null));
    }
}
