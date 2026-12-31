package dev.xiaohanglyu.incidentcopilot.mcp.client;

import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.PushPromiseHandler;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * An {@link HttpClient} that remembers how the last failed POST ended. The MCP SDK puts
 * the status only in an exception's text and drops the headers, while a retry depends on
 * both. Sending works exactly as in the client it wraps.
 */
final class ResponseRecordingHttpClient extends HttpClient {

    /**
     * How a POST failed: with a status and headers, or with a network error.
     */
    record FailedPost(int statusCode, HttpHeaders headers, Throwable networkError) {
    }

    private final HttpClient delegate;
    private volatile FailedPost failedPost;

    ResponseRecordingHttpClient(HttpClient delegate) {
        this.delegate = delegate;
    }

    Optional<FailedPost> findFailedPost() {
        return Optional.ofNullable(failedPost);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> bodyHandler) {
        return recordFailedPost(request, delegate.sendAsync(request, bodyHandler));
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> bodyHandler,
            PushPromiseHandler<T> pushPromiseHandler) {
        return recordFailedPost(request, delegate.sendAsync(request, bodyHandler, pushPromiseHandler));
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, BodyHandler<T> bodyHandler) {
        throw new UnsupportedOperationException("The MCP transport sends asynchronously");
    }

    // Only a POST carries a message. The transport may also open an optional GET stream,
    // which a server is free to refuse.
    private <T> CompletableFuture<HttpResponse<T>> recordFailedPost(HttpRequest request,
            CompletableFuture<HttpResponse<T>> exchange) {
        if (!request.method().equals("POST")) {
            return exchange;
        }

        return exchange.whenComplete((response, error) -> {
            if (error != null) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause()
                        : error;
                failedPost = new FailedPost(0, null, cause);
            } else if (response.statusCode() < 200 || response.statusCode() > 299) {
                failedPost = new FailedPost(response.statusCode(), response.headers(), null);
            }
        });
    }

    @Override
    public void shutdownNow() {
        delegate.shutdownNow();
    }

    @Override
    public Optional<CookieHandler> cookieHandler() {
        return delegate.cookieHandler();
    }

    @Override
    public Optional<Duration> connectTimeout() {
        return delegate.connectTimeout();
    }

    @Override
    public Redirect followRedirects() {
        return delegate.followRedirects();
    }

    @Override
    public Optional<ProxySelector> proxy() {
        return delegate.proxy();
    }

    @Override
    public SSLContext sslContext() {
        return delegate.sslContext();
    }

    @Override
    public SSLParameters sslParameters() {
        return delegate.sslParameters();
    }

    @Override
    public Optional<Authenticator> authenticator() {
        return delegate.authenticator();
    }

    @Override
    public Version version() {
        return delegate.version();
    }

    @Override
    public Optional<Executor> executor() {
        return delegate.executor();
    }

    /**
     * Hands an existing client to the SDK, which accepts only a builder and sets nothing on
     * it but the connect timeout.
     */
    static final class PreparedBuilder implements HttpClient.Builder {

        private final HttpClient preparedClient;

        PreparedBuilder(HttpClient preparedClient) {
            this.preparedClient = preparedClient;
        }

        @Override
        public HttpClient build() {
            return preparedClient;
        }

        @Override
        public Builder connectTimeout(Duration duration) {
            return this;
        }

        @Override
        public Builder cookieHandler(CookieHandler cookieHandler) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder sslContext(SSLContext sslContext) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder sslParameters(SSLParameters sslParameters) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder executor(Executor executor) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder followRedirects(Redirect policy) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder version(Version version) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder priority(int priority) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder proxy(ProxySelector proxySelector) {
            throw createAlreadyPrepared();
        }

        @Override
        public Builder authenticator(Authenticator authenticator) {
            throw createAlreadyPrepared();
        }

        private static UnsupportedOperationException createAlreadyPrepared() {
            return new UnsupportedOperationException("The client is already configured");
        }
    }
}
