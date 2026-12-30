package dev.xiaohanglyu.incidentcopilot.access.filter;

import java.io.IOException;

import dev.xiaohanglyu.incidentcopilot.access.domain.AccountState;
import dev.xiaohanglyu.incidentcopilot.access.domain.AccountStatus;
import dev.xiaohanglyu.incidentcopilot.access.exception.AccessErrors;
import dev.xiaohanglyu.incidentcopilot.access.repository.UserRepository;
import dev.xiaohanglyu.incidentcopilot.authentication.AuthenticatedUser;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiErrorHandler;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiErrorWriter;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Checks, on every signed-in API request, that the session's account is still usable,
 * reading it from PostgreSQL rather than trusting the session.
 *
 * <ul>
 * <li>A disabled account: the session is invalidated and the request gets 403
 * {@code USER_DISABLED}. The next request with that cookie has no session, so 401.</li>
 * <li>A session version that does not match the account, or is missing because the
 * session predates versions: invalidated, 401. Disabling raises the version, so a session
 * from before a disable stays dead after reactivation.</li>
 * <li>PostgreSQL unavailable: 503 {@code AUTHORIZATION_UNAVAILABLE}; nothing is let
 * through.</li>
 * </ul>
 */
public class AccountSessionFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AccountSessionFilter.class);

    private final UserRepository userRepository;
    private final ApiErrorWriter apiErrorWriter;

    public AccountSessionFilter(UserRepository userRepository, ApiErrorWriter apiErrorWriter) {
        this.userRepository = userRepository;
        this.apiErrorWriter = apiErrorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(request.getContextPath() + "/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            filterChain.doFilter(request, response);
            return;
        }
        AccountState account;
        try {
            account = userRepository.findAccountState(user.userId()).orElse(null);
        } catch (DataAccessException exception) {
            log.error("Could not check the session's account; the request is refused", exception);
            ApiException unavailable = AccessErrors.authorizationUnavailable();
            apiErrorWriter.write(response, unavailable.status(), unavailable.code(), unavailable.getMessage());
            return;
        }

        if (account != null && account.status() == AccountStatus.DISABLED) {
            endSession(request);
            apiErrorWriter.write(response, HttpStatus.FORBIDDEN, AccessErrors.USER_DISABLED, "This account is disabled.");
            return;
        }

        if (account == null || user.sessionVersion() == null || user.sessionVersion() != account.sessionVersion()) {
            endSession(request);
            apiErrorWriter.write(response, HttpStatus.UNAUTHORIZED, ApiErrorHandler.UNAUTHENTICATED,
                    ApiErrorHandler.UNAUTHENTICATED_MESSAGE);
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static void endSession(HttpServletRequest request) {
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);

        if (session != null) {
            session.invalidate();
        }
    }
}
