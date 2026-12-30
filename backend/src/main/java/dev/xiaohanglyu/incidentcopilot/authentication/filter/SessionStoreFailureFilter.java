package dev.xiaohanglyu.incidentcopilot.authentication.filter;

import java.io.IOException;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiErrorWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns a failure of the Redis session store into a 503.
 *
 * <p>It wraps Spring Session's filter, so it sees store failures both when the session is
 * read and when it is saved or deleted. Data access exceptions from controllers never
 * reach it, because {@code ApiErrorHandler} answers those, and sign-in turns a database
 * failure into a failed sign-in; so whatever arrives here comes from the session store.
 *
 * <p>Because the failure propagates instead of being swallowed, a logout whose session
 * could not be deleted is never reported as a success.
 */
public class SessionStoreFailureFilter extends OncePerRequestFilter {

    static final String AUTHENTICATION_UNAVAILABLE = "AUTHENTICATION_UNAVAILABLE";

    private static final Logger log = LoggerFactory.getLogger(SessionStoreFailureFilter.class);

    private final ApiErrorWriter apiErrorWriter;

    public SessionStoreFailureFilter(ApiErrorWriter apiErrorWriter) {
        this.apiErrorWriter = apiErrorWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        try {
            filterChain.doFilter(request, response);
        } catch (DataAccessException exception) {
            log.error("The session store failed", exception);

            if (response.isCommitted()) {
                throw exception;
            }
            // Not reset(): that would also drop the X-Request-ID header.
            response.resetBuffer();
            apiErrorWriter.write(response, HttpStatus.SERVICE_UNAVAILABLE, AUTHENTICATION_UNAVAILABLE,
                    "Sign-in is temporarily unavailable. Try again later.");
        }
    }
}
