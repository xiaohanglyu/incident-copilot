package dev.xiaohanglyu.incidentcopilot.chat.controller;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import dev.xiaohanglyu.incidentcopilot.chat.dto.ChatDelta;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiError;
import dev.xiaohanglyu.incidentcopilot.common.exception.ApiException;
import dev.xiaohanglyu.incidentcopilot.model.exception.ModelErrors;
import org.reactivestreams.Subscription;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.Disposables;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

/**
 * Writes a streamed reply as server-sent events, for Project Chat and investigation chat:
 * a {@code delta} per piece of text, then one {@code done}, or one {@code error} carrying
 * the same body an error response would.
 *
 * <p>A comment goes out every half second while the model is quiet, so a client that has
 * gone away is noticed: the write fails and the model call is cancelled. The servlet
 * container's error or timeout callbacks cancel it too. The emitter's own timeout is a
 * backstop: the model call's deadline ends the stream first.
 */
public final class ChatEventStream extends BaseSubscriber<String> {

    private static final Duration EMITTER_MARGIN = Duration.ofSeconds(10);
    private static final Duration HEARTBEAT = Duration.ofMillis(500);

    private final SseEmitter emitter;
    private final String requestId;
    private final Disposable.Swap heartbeat = Disposables.swap();

    private ChatEventStream(SseEmitter emitter, String requestId) {
        this.emitter = emitter;
        this.requestId = requestId;
    }

    /**
     * Starts the reply and returns the emitter for the handler to return.
     *
     * @param requestId the request's ID, read on the request thread: the MDC does not
     *        follow the reply to the threads that deliver it
     */
    public static SseEmitter open(Flux<String> deltas, Duration deadline, String requestId) {
        SseEmitter emitter = new SseEmitter(deadline.plus(EMITTER_MARGIN).toMillis());
        ChatEventStream stream = new ChatEventStream(emitter, requestId);

        emitter.onCompletion(stream::dispose);
        emitter.onTimeout(stream::dispose);
        emitter.onError(error -> stream.dispose());

        deltas.subscribe(stream);
        stream.heartbeat.update(Flux.interval(HEARTBEAT).subscribe(beat -> stream.sendHeartbeat()));
        return emitter;
    }

    @Override
    protected void hookFinally(SignalType signal) {
        heartbeat.dispose();
    }

    @Override
    protected void hookOnSubscribe(Subscription subscription) {
        subscription.request(Long.MAX_VALUE);
    }

    @Override
    protected void hookOnNext(String text) {
        send("delta", new ChatDelta(text));
    }

    @Override
    protected void hookOnComplete() {
        if (send("done", Map.of())) {
            emitter.complete();
        }
    }

    @Override
    protected void hookOnError(Throwable failure) {
        ApiException error = failure instanceof ApiException apiException ? apiException : ModelErrors.providerError();
        if (send("error", new ApiError(error.code(), error.getMessage(), requestId, List.of()))) {
            emitter.complete();
        }
    }

    private void sendHeartbeat() {
        try {
            emitter.send(SseEmitter.event().comment("keep-alive"));
        } catch (IOException | IllegalStateException clientGone) {
            dispose();
        }
    }

    /** Writes one event; on failure the client is gone, so the model call is cancelled. */
    private boolean send(String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException clientGone) {
            dispose();
            return false;
        }
    }
}
