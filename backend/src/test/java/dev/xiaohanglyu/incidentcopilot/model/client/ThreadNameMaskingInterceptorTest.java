package dev.xiaohanglyu.incidentcopilot.model.client;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.Request;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ThreadNameMaskingInterceptorTest {

    private final String originalName = Thread.currentThread().getName();

    @AfterEach
    void restoreName() {
        Thread.currentThread().setName(originalName);
    }

    @Test
    void replacesTheUrlOkHttpPutsInTheThreadName() throws IOException {
        Thread.currentThread().setName("OkHttp http://192.0.2.81:8080/...");

        intercept();

        assertThat(Thread.currentThread().getName()).isEqualTo(ThreadNameMaskingInterceptor.THREAD_NAME);
    }

    @Test
    void leavesTheCallersThreadNameAloneOnASynchronousCall() throws IOException {
        Thread.currentThread().setName("http-nio-8080-exec-1");

        intercept();

        assertThat(Thread.currentThread().getName()).isEqualTo("http-nio-8080-exec-1");
    }

    private static void intercept() throws IOException {
        Interceptor.Chain chain = mock(Interceptor.Chain.class);
        Request request = new Request.Builder().url("http://192.0.2.81:8080/v1/chat/completions").build();
        when(chain.request()).thenReturn(request);

        new ThreadNameMaskingInterceptor().intercept(chain);
    }
}
