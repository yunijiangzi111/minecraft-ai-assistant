package mcassistant.core;

import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One sequential request stage at a time. Only the game thread submits, cancels or resets.
 * Cancellation can interrupt the HTTP wait, but cannot retract a request already received.
 * The owning flow also checks its generation on return to the game thread.
 */
public final class RequestWorker {
    private final Executor executor;
    private FutureTask<Void> current;
    private AtomicInteger started = new AtomicInteger();

    public RequestWorker(Executor executor) {
        this.executor = executor;
    }

    public void execute(Runnable action) {
        AtomicInteger session = started;
        current = new FutureTask<>(() -> {
            session.incrementAndGet();
            action.run();
        }, null) {
            @Override
            protected void done() {
                // Preserve Executor.execute's error reporting for unexpected programming errors.
                if (state() == State.FAILED) throw new IllegalStateException("Request task failed", exceptionNow());
            }
        };
        executor.execute(current);
    }

    public int started() {
        return started.get();
    }

    public void cancel() {
        if (current != null) current.cancel(true);
        current = null;
    }

    public void reset() {
        cancel();
        started = new AtomicInteger();
    }
}
