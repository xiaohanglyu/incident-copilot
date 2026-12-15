package dev.xiaohanglyu.incidentcopilot.authentication;

import java.io.IOException;

import dev.xiaohanglyu.incidentcopilot.platform.web.ApiErrorHandler;
import dev.xiaohanglyu.incidentcopilot.platform.web.ApiErrorWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

/**
 * Answers security failures with the API error body instead of a redirect or an HTML
 * page.
 *
 * <p>No session, or an expired one, gives 401: an API client must not be sent to
 * Keycloak. A signed-in request that is refused, which today means a missing or invalid
 * CSRF token, gives 403.
 */
class SecurityErrorResponder implements AuthenticationEntryPoint, AccessDeniedHandler {

    static final String FORBIDDEN = "FORBIDDEN";

    private final ApiErrorWriter apiErrorWriter;
    private final SecurityContextHolderStrategy securityContextHolderStrategy;
    private final AuthenticationTrustResolver trustResolver = new AuthenticationTrustResolverImpl();

    SecurityErrorResponder(ApiErrorWriter apiErrorWriter,
            SecurityContextHolderStrategy securityContextHolderStrategy) {
        this.apiErrorWriter = apiErrorWriter;
        this.securityContextHolderStrategy = securityContextHolderStrategy;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        apiErrorWriter.write(response, HttpStatus.UNAUTHORIZED, ApiErrorHandler.UNAUTHENTICATED,
                ApiErrorHandler.UNAUTHENTICATED_MESSAGE);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception)
            throws IOException {
        // The CSRF filter runs before anonymous requests are told apart, so a write
        // without a session lands here too. It is unauthenticated, not forbidden.
        if (!isSignedIn()) {
            commence(request, response, null);
            return;
        }
        apiErrorWriter.write(response, HttpStatus.FORBIDDEN, FORBIDDEN, "The request was refused.");
    }

    private boolean isSignedIn() {
        var authentication = securityContextHolderStrategy.getContext().getAuthentication();
        return trustResolver.isAuthenticated(authentication);
    }
}
