package dev.xiaohanglyu.incidentcopilot.model.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/**
 * The model registry's and model calls' errors. Messages never carry provider detail.
 */
public final class ModelErrors {

    public static final String MODEL_PROVIDER_ERROR = "MODEL_PROVIDER_ERROR";
    public static final String MODEL_TIMEOUT = "MODEL_TIMEOUT";

    private ModelErrors() {
    }

    public static ApiException providerNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MODEL_PROVIDER_NOT_FOUND", "Model provider not found.");
    }

    public static ApiException modelNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MODEL_NOT_FOUND", "Model not found.");
    }

    public static ApiException providerUnavailable() {
        return new ApiException(HttpStatus.CONFLICT, "MODEL_PROVIDER_UNAVAILABLE",
                "The model provider is disabled or missing its key.");
    }

    public static ApiException connectionTestNotSupported() {
        return new ApiException(HttpStatus.CONFLICT, "CONNECTION_TEST_NOT_SUPPORTED",
                "Connection tests are not supported for this provider type.");
    }

    public static ApiException modelUnavailable() {
        return new ApiException(HttpStatus.CONFLICT, "MODEL_UNAVAILABLE", "The model is not available.");
    }

    public static ApiException providerError() {
        return new ApiException(HttpStatus.BAD_GATEWAY, MODEL_PROVIDER_ERROR, "The model provider failed to answer.");
    }

    public static ApiException timeout() {
        return new ApiException(HttpStatus.GATEWAY_TIMEOUT, MODEL_TIMEOUT, "The model timed out.");
    }
}
