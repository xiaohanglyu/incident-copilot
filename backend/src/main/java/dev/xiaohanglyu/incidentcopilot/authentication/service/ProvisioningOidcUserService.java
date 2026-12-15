package dev.xiaohanglyu.incidentcopilot.authentication.service;

import dev.xiaohanglyu.incidentcopilot.access.domain.ProvisionedUser;
import dev.xiaohanglyu.incidentcopilot.access.domain.VerifiedProfile;
import dev.xiaohanglyu.incidentcopilot.access.service.AccountSignIn;
import dev.xiaohanglyu.incidentcopilot.access.service.AccountSignIn.AccountDisabledException;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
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
 * Turns a validated OIDC sign-in into a local user. A disabled account is refused here,
 * so it never gets a session.
 *
 * <p>Spring Security calls this after it has validated the ID token and its nonce, and
 * before it creates the authenticated session. That order is what lets a failed check or
 * a failed database write end the sign-in with no session at all.
 */
public class ProvisioningOidcUserService implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private static final Logger log = LoggerFactory.getLogger(ProvisioningOidcUserService.class);

    private final OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService;
    private final AccessTokenVerifier accessTokenVerifier;
    private final AccountSignIn accountSignIn;

    public ProvisioningOidcUserService(OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService,
            AccessTokenVerifier accessTokenVerifier, AccountSignIn accountSignIn) {
        this.oidcUserService = oidcUserService;
        this.accessTokenVerifier = accessTokenVerifier;
        this.accountSignIn = accountSignIn;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) {
        OidcIdToken idToken = userRequest.getIdToken();
        accessTokenVerifier.verify(userRequest.getAccessToken().getTokenValue(), idToken.getSubject());

        OidcUser oidcUser = oidcUserService.loadUser(userRequest);
        ProvisionedUser user = provision(oidcUser);
        return new AuthenticatedUser(user.id(), user.sessionVersion(), oidcUser.getAuthorities(),
                oidcUser.getIdToken(), oidcUser.getUserInfo());
    }

    private ProvisionedUser provision(OidcUser oidcUser) {
        try {
            // Identity comes from the validated ID token. The profile claims may also come
            // from the userinfo response, which Spring checks against the same subject.
            OidcIdToken idToken = oidcUser.getIdToken();
            String issuer = idToken.getIssuer() == null ? null : idToken.getIssuer().toString();
            return accountSignIn.signIn(
                    new VerifiedProfile(issuer, idToken.getSubject(), oidcUser.getFullName(), oidcUser.getEmail()));
        } catch (AccountDisabledException exception) {
            throw signInFailed(OAuth2ErrorCodes.ACCESS_DENIED, "The account is disabled");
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
