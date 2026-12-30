package dev.xiaohanglyu.incidentcopilot.authentication;

import java.io.Serial;
import java.util.Collection;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/**
 * The principal of a signed-in session: the OIDC user plus the local user id it was
 * provisioned as.
 *
 * <p>It is serialized into the Redis session, which keeps the ID token on the backend
 * for the logout request to Keycloak. Code that needs to know who is calling uses
 * {@link #userId()}, never the token claims.
 *
 * <p>{@link #sessionVersion()} is the account's session version at sign-in. A session
 * whose version no longer matches the account, or that has none because it was issued
 * before versions existed, is rejected.
 */
public class AuthenticatedUser extends DefaultOidcUser {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID userId;

    // Boxed on purpose: a session serialized before this field existed reads back as null.
    private final Long sessionVersion;

    public AuthenticatedUser(UUID userId, Long sessionVersion, Collection<? extends GrantedAuthority> authorities,
            OidcIdToken idToken, OidcUserInfo userInfo) {
        super(authorities, idToken, userInfo);
        this.userId = userId;
        this.sessionVersion = sessionVersion;
    }

    public UUID userId() {
        return userId;
    }

    /**
     * The session version stored at sign-in, or null for a session older than versions.
     */
    public Long sessionVersion() {
        return sessionVersion;
    }
}
