package dev.xiaohanglyu.incidentcopilot.investigation.controller;

import java.util.List;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiError;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * A malformed investigation request, such as unreadable JSON or an ID that is not a UUID, is
 * {@code INVALID_REQUEST}, as for the access and chat endpoints.
 */
@RestControllerAdvice(basePackageClasses = InvestigationRequestErrorHandler.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class InvestigationRequestErrorHandler {

    @ExceptionHandler({ HttpMessageNotReadableException.class, TypeMismatchException.class })
    ResponseEntity<ApiError> handleMalformedRequest(Exception exception) {
        ApiError error = new ApiError(ApiException.INVALID_REQUEST, "The request is malformed.", RequestId.current(),
                List.of());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(error);
    }
}
