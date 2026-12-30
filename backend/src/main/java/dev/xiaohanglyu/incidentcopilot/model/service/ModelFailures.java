package dev.xiaohanglyu.incidentcopilot.model.service;

import java.io.InterruptedIOException;
import java.util.concurrent.TimeoutException;

import com.openai.errors.OpenAIServiceException;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;

/**
 * Turns whatever a model call threw into {@code MODEL_TIMEOUT} or
 * {@code MODEL_PROVIDER_ERROR}, and describes it for the log without its message:
 * provider errors can quote the request or the response.
 */
final class ModelFailures {

    private ModelFailures() {
    }

    static ApiException translate(Throwable failure) {
        if (failure instanceof ApiException apiException) {
            return apiException;
        }

        if (isTimeout(failure)) {
            return ModelErrors.timeout();
        }

        return ModelErrors.providerError();
    }

    /**
     * The exception types along the cause chain, plus the provider's HTTP status if any.
     */
    static String describe(Throwable failure) {
        StringBuilder description = new StringBuilder();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (!description.isEmpty()) {
                description.append(" <- ");
            }
            description.append(cause.getClass().getName());

            if (cause instanceof OpenAIServiceException serviceException) {
                description.append(" (status ").append(serviceException.statusCode()).append(')');
            }

            if (cause.getCause() == cause) {
                break;
            }
        }
        return description.toString();
    }

    private static boolean isTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof TimeoutException || cause instanceof InterruptedIOException) {
                return true;
            }

            if (cause.getCause() == cause) {
                return false;
            }
        }
        return false;
    }
}
