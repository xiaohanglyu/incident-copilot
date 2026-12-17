package dev.xiaohanglyu.incidentcopilot.common.exception;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns exceptions into {@link ApiError} responses.
 *
 * <p>Extending {@link ResponseEntityExceptionHandler} keeps the status codes Spring
 * already chooses for framework failures, such as 404 and 405, while replacing their
 * bodies with the one error shape. Anything the framework does not recognise becomes a
 * 500 whose detail stays in the logs.
 *
 * <p>Every error names its content type, so it is written as JSON even when the request
 * accepted only something else, such as a chat stream's {@code text/event-stream}.
 */
@RestControllerAdvice
public class ApiErrorHandler extends ResponseEntityExceptionHandler {

    static final String VALIDATION_FAILED = "VALIDATION_FAILED";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    public static final String UNAUTHENTICATED_MESSAGE = "Sign in to continue.";
    public static final String FORBIDDEN = "FORBIDDEN";
    public static final String FORBIDDEN_MESSAGE = "The request was refused.";

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

    /**
     * A handler that finds the session no longer identifies a usable user. The security
     * filters answer every other unauthenticated request before a handler runs.
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiError> handleAuthenticationException(AuthenticationException exception) {
        ApiError error = ApiError.of(UNAUTHENTICATED, UNAUTHENTICATED_MESSAGE);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(error);
    }

    /** A failure that already names its status and code. */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApiException(ApiException exception) {
        return ResponseEntity.status(exception.status()).contentType(MediaType.APPLICATION_JSON)
                .body(ApiError.of(exception.code(), exception.getMessage()));
    }

    /**
     * Method security refused the call, or a write found the actor no longer allowed. The
     * request rules have already turned away anyone without a session.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> handleAccessDeniedException(AccessDeniedException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON)
                .body(ApiError.of(FORBIDDEN, FORBIDDEN_MESSAGE));
    }

    /** Last resort for exceptions no other handler claims. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpectedException(Exception exception) {
        // The MDC puts the request id on this entry, which is what links it to the response.
        log.error("Unhandled exception", exception);
        ApiError error = ApiError.of(INTERNAL_ERROR, "An unexpected error occurred.");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.APPLICATION_JSON)
                .body(error);
    }

    /** A request body that is not readable JSON, or has a field of the wrong type. */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(exception, malformedRequest(), headers, status, request);
    }

    /** A path variable or query parameter that cannot be converted, such as an ID that is not a UUID. */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException exception, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(exception, malformedRequest(), headers, status, request);
    }

    /** A request body that failed bean validation. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<ApiError.FieldError> fieldErrors = new ArrayList<>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            fieldErrors.add(new ApiError.FieldError(fieldError.getField(), messageOf(fieldError)));
        }
        for (ObjectError objectError : exception.getBindingResult().getGlobalErrors()) {
            fieldErrors.add(new ApiError.FieldError(objectError.getObjectName(), messageOf(objectError)));
        }
        return handleExceptionInternal(exception, validationFailed(fieldErrors), headers, status, request);
    }

    /** A path variable, query parameter, or header that failed its constraints. */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException exception, HttpHeaders headers, HttpStatusCode status,
            WebRequest request) {
        List<ApiError.FieldError> fieldErrors = new ArrayList<>();
        exception.getParameterValidationResults().forEach(result -> {
            String parameterName = result.getMethodParameter().getParameterName();
            result.getResolvableErrors().forEach(resolvableError -> {
                // A @Valid object argument reports the field; a constrained parameter
                // reports only the constraint, so the parameter name identifies it.
                String field = resolvableError instanceof FieldError fieldError ? fieldError.getField()
                        : parameterName;
                fieldErrors.add(new ApiError.FieldError(field, messageOf(resolvableError.getDefaultMessage())));
            });
        });
        return handleExceptionInternal(exception, validationFailed(fieldErrors), headers, status, request);
    }

    /**
     * Replaces the body Spring would have produced, so framework failures answer with
     * {@link ApiError} rather than a problem detail.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception exception, Object body, HttpHeaders headers,
            HttpStatusCode statusCode, WebRequest request) {
        Object errorBody = body instanceof ApiError ? body : genericError(statusCode);
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.putAll(headers);
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
        return super.handleExceptionInternal(exception, errorBody, jsonHeaders, statusCode, request);
    }

    private static ApiError malformedRequest() {
        return ApiError.of(ApiException.INVALID_REQUEST, "The request is malformed.");
    }

    private static ApiError validationFailed(List<ApiError.FieldError> fieldErrors) {
        return ApiError.ofFieldErrors(VALIDATION_FAILED, "Request validation failed.", fieldErrors);
    }

    /**
     * Describes a framework failure using nothing but its status, which keeps internal
     * exception detail out of the response.
     */
    private static ApiError genericError(HttpStatusCode statusCode) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        if (status == null) {
            return ApiError.of("REQUEST_FAILED", "The request could not be completed.");
        }
        return ApiError.of(status.name(), status.getReasonPhrase() + ".");
    }

    private static String messageOf(ObjectError error) {
        return messageOf(error.getDefaultMessage());
    }

    /** Validation messages come from the constraint, which is not required to define one. */
    private static String messageOf(String defaultMessage) {
        return defaultMessage == null ? "is invalid" : defaultMessage;
    }
}
