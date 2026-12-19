package dev.xiaohanglyu.incidentcopilot.common.exception;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;

/**
 * The body of every error response.
 *
 * <p>It carries only what a client can act on: a stable {@code code}, a message safe to
 * display, the request identifier to quote when reporting the failure, and the offending
 * fields when the request failed validation. Exception types, messages, and stack traces
 * never appear here; they go to the logs under the same request identifier.
 *
 * @param fieldErrors one entry per field violation, omitted for other failures
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(String code, String message, String requestId, List<FieldError> fieldErrors) {

    /** A single field that failed validation. */
    public record FieldError(String field, String message) {
    }

    static ApiError of(String code, String message) {
        return new ApiError(code, message, RequestId.current(), List.of());
    }

    static ApiError ofFieldErrors(String code, String message, List<FieldError> fieldErrors) {
        return new ApiError(code, message, RequestId.current(), List.copyOf(fieldErrors));
    }
}
