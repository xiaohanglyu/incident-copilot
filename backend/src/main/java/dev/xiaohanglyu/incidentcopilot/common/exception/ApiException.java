package dev.xiaohanglyu.incidentcopilot.common.exception;

import org.springframework.http.HttpStatus;

/**
 * A failure a client can act on, with the status and stable code {@link ApiErrorHandler}
 * answers it with. The message is shown to the client, so it must not carry internal
 * detail.
 */
public class ApiException extends RuntimeException {

    public static final String INVALID_REQUEST = "INVALID_REQUEST";

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static ApiException invalidRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, INVALID_REQUEST, message);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
