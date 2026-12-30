package dev.xiaohanglyu.incidentcopilot.model.client;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSource;

/**
 * Makes closing a provider's response hang up on the provider.
 *
 * <p>When a reply is stopped, Spring AI closes the streamed response from another thread
 * while the stream thread is still reading it. OkHttp's close is not safe to call during a
 * read: it fails part way, the failure is swallowed, and the connection stays open, so the
 * provider keeps generating until the call timeout. Cancelling the call first closes the
 * socket from any thread, and the provider sees the hang-up at once. A call that already
 * finished has nothing left to cancel, so pooled connections stay reusable.
 */
final class CallCancellingInterceptor implements Interceptor {

    @Override
    public Response intercept(Chain chain) throws IOException {
        Response response = chain.proceed(chain.request());
        ResponseBody body = response.body();

        if (body == null) {
            return response;
        }
        return response.newBuilder().body(new CancellingBody(body, chain.call())).build();
    }

    private static final class CancellingBody extends ResponseBody {

        private final ResponseBody delegate;
        private final Call call;

        private CancellingBody(ResponseBody delegate, Call call) {
            this.delegate = delegate;
            this.call = call;
        }

        @Override
        public MediaType contentType() {
            return delegate.contentType();
        }

        @Override
        public long contentLength() {
            return delegate.contentLength();
        }

        @Override
        public BufferedSource source() {
            return delegate.source();
        }

        @Override
        public void close() {
            call.cancel();
            delegate.close();
        }
    }
}
