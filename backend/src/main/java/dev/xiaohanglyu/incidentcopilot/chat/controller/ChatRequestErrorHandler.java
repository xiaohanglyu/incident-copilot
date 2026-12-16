package dev.xiaohanglyu.incidentcopilot.chat.controller;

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
 * Spec 007 answers a malformed chat request, such as unreadable JSON or a project ID
 * that is not a UUID, with {@code INVALID_REQUEST}, as 003 does for its endpoints.
 */
@RestControllerAdvice(basePackageClasses = ChatRequestErrorHandler.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class ChatRequestErrorHandler {

    @ExceptionHandler({ HttpMessageNotReadableException.class, TypeMismatchException.class })
    ResponseEntity<ApiError> handleMalformedRequest(Exception exception) {
        ApiError error = new ApiError(ApiException.INVALID_REQUEST, "The request is malformed.", RequestId.current(),
                List.of());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(error);
    }
}
