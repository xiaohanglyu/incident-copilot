package dev.xiaohanglyu.incidentcopilot.model.client;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.Response;

/**
 * Keeps the provider's address out of log lines.
 *
 * <p>OkHttp names the thread of an asynchronous call after the request URL, and the log
 * pattern prints thread names, so a failed call would log a network address. This gives
 * the thread a fixed name for the rest of the call. OkHttp puts the old name back when the
 * call ends. A synchronous call runs on the caller's thread, which keeps its own name.
 */
final class ThreadNameMaskingInterceptor implements Interceptor {

    static final String THREAD_NAME = "OkHttp model-call";

    private static final String OKHTTP_CALL_PREFIX = "OkHttp http";

    @Override
    public Response intercept(Chain chain) throws IOException {
        Thread thread = Thread.currentThread();

        if (thread.getName().startsWith(OKHTTP_CALL_PREFIX)) {
            thread.setName(THREAD_NAME);
        }
        return chain.proceed(chain.request());
    }
}
