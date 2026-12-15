package dev.xiaohanglyu.incidentcopilot.common.exception;

import java.io.IOException;

import dev.xiaohanglyu.incidentcopilot.common.filter.RequestIdFilter;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes an {@link ApiError} straight to the servlet response.
 *
 * <p>For failures raised in servlet filters, such as the security filters, which run
 * before any controller and so never reach {@link ApiErrorHandler}. The body has the
 * same shape and the same request identifier as the header {@link RequestIdFilter} set.
 */
@Component
public class ApiErrorWriter {

    private final JsonMapper jsonMapper;

    public ApiErrorWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void write(HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), ApiError.of(code, message));
    }
}
