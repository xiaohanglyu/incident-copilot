package dev.xiaohanglyu.incidentcopilot.access;

import dev.xiaohanglyu.incidentcopilot.platform.web.ApiError;
import dev.xiaohanglyu.incidentcopilot.platform.web.RequestId;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * Spec 003 answers every malformed request to its endpoints with {@code INVALID_REQUEST}:
 * unreadable JSON, a path ID that is not a UUID, a wrongly typed field. Ordered ahead of
 * the global handler, and limited to this package, so other APIs keep their codes.
 */
@RestControllerAdvice(basePackageClasses = AccessRequestErrorHandler.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class AccessRequestErrorHandler {

    @ExceptionHandler({ HttpMessageNotReadableException.class, TypeMismatchException.class })
    ResponseEntity<ApiError> handleMalformedRequest(Exception exception) {
        ApiError error = new ApiError(AccessErrors.INVALID_REQUEST, "The request is malformed.", RequestId.current(),
                List.of());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(error);
    }
}
