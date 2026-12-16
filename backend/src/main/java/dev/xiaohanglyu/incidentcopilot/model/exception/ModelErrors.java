package dev.xiaohanglyu.incidentcopilot.model.exception;

import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import org.springframework.http.HttpStatus;

/** The model registry's client errors. */
public final class ModelErrors {

    private ModelErrors() {
    }

    public static ApiException providerNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MODEL_PROVIDER_NOT_FOUND", "Model provider not found.");
    }

    public static ApiException modelNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MODEL_NOT_FOUND", "Model not found.");
    }
}
