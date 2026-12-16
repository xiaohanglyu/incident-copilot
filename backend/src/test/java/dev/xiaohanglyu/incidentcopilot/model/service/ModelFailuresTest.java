package dev.xiaohanglyu.incidentcopilot.model.service;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import com.openai.core.JsonValue;
import com.openai.core.http.Headers;
import com.openai.errors.InternalServerException;
import com.openai.errors.OpenAIIoException;
import com.openai.models.ErrorObject;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ModelFailuresTest {

    private static final String DETAIL = "Upstream said: secret-detail";

    @Test
    void treatsAnExpiredDeadlineOrSocketTimeoutAsATimeout() {
        assertTimeout(new TimeoutException());
        assertTimeout(new OpenAIIoException("Request failed", new InterruptedIOException("timeout")));
        assertTimeout(new CompletionException(new SocketTimeoutException("read timed out")));
    }

    @Test
    void treatsEverythingElseAsAProviderError() {
        assertProviderError(new OpenAIIoException("Connection refused", new IOException("refused")));
        assertProviderError(serverError());
        assertProviderError(new IllegalStateException(DETAIL));
    }

    @Test
    void keepsAnErrorThatIsAlreadyAnApiError() {
        ApiException unavailable = ModelErrors.modelUnavailable();

        assertThat(ModelFailures.translate(unavailable)).isSameAs(unavailable);
    }

    @Test
    void describesTheCauseChainAndStatusWithoutAnyMessage() {
        String description = ModelFailures.describe(new CompletionException(serverError()));

        assertThat(description).isEqualTo(
                "java.util.concurrent.CompletionException <- com.openai.errors.InternalServerException (status 500)");
        assertThat(description).doesNotContain("secret-detail");
    }

    private static InternalServerException serverError() {
        return InternalServerException.builder()
                .statusCode(500)
                .headers(Headers.builder().build())
                .error(ErrorObject.builder().message(DETAIL).type("server_error").code(JsonValue.from(null))
                        .param(JsonValue.from(null)).build())
                .build();
    }

    private static void assertTimeout(Throwable failure) {
        ApiException translated = ModelFailures.translate(failure);

        assertThat(translated.code()).isEqualTo(ModelErrors.MODEL_TIMEOUT);
        assertThat(translated.status()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
    }

    private static void assertProviderError(Throwable failure) {
        ApiException translated = ModelFailures.translate(failure);

        assertThat(translated.code()).isEqualTo(ModelErrors.MODEL_PROVIDER_ERROR);
        assertThat(translated.status()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(translated.getMessage()).doesNotContain("secret-detail");
    }
}
