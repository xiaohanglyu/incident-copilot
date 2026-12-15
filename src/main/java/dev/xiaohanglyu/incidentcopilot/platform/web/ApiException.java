package dev.xiaohanglyu.incidentcopilot.platform.web;

import org.springframework.http.HttpStatus;

/**
 * A failure a client can act on, with the status and stable code {@link ApiErrorHandler}
 * answers it with. The message is shown to the client, so it must not carry internal
 * detail.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
