package dev.xiaohanglyu.incidentcopilot.common.filter;

import org.slf4j.MDC;

/**
 * The identifier of the HTTP request being handled on the current thread.
 *
 * <p>{@link RequestIdFilter} assigns it, the logging pattern reads it from the MDC, and
 * error responses report it so a client can quote one value when reporting a failure.
 */
public final class RequestId {

    /** Response header carrying the identifier back to the client. */
    public static final String HEADER = "X-Request-ID";

    /** MDC key referenced by the logging pattern in application.yml. */
    public static final String MDC_KEY = "requestId";

    private RequestId() {
    }

    /**
     * Returns the current request's identifier, or an empty string when called outside
     * a request.
     */
    public static String current() {
        String requestId = MDC.get(MDC_KEY);
        return requestId == null ? "" : requestId;
    }
}
