package mcassistant.core;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Bound the entire exchange, including a stalled response body on Java 21. */
public final class BoundedHttp {
    public static final int MAX_BYTES = 1 << 20;

    private BoundedHttp() {}

    public static final class TooLarge extends IOException {}

    public static HttpResponse<String> send(HttpClient http, HttpRequest request)
            throws IOException, InterruptedException {
        long nanos = request.timeout().orElseThrow().toNanos();
        var pending = http.sendAsync(request, info -> info.statusCode() == 200
                ? new LimitedBody() : HttpResponse.BodySubscribers.replacing(""));
        try {
            return pending.get(nanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            pending.cancel(true);
            throw new HttpTimeoutException("Response deadline exceeded");
        } catch (InterruptedException e) {
            pending.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException(e.getCause());
        }
    }

    /** Check actual bytes before buffering, independent of Content-Length and transfer framing. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<String> {
        private final HttpResponse.BodySubscriber<String> delegate =
                HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        private Flow.Subscription subscription;
        private int remaining = MAX_BYTES;
        private boolean rejected;

        @Override
        public CompletionStage<String> getBody() {
            return delegate.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            delegate.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (rejected) return;
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > remaining) {
                    rejected = true;
                    delegate.onError(new TooLarge());
                    subscription.cancel();
                    return;
                }
                remaining -= buffer.remaining();
            }
            delegate.onNext(buffers);
        }

        @Override
        public void onError(Throwable error) {
            if (!rejected) delegate.onError(error);
        }

        @Override
        public void onComplete() {
            if (!rejected) delegate.onComplete();
        }
    }
}
