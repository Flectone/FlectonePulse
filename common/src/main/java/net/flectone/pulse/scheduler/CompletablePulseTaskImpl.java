package net.flectone.pulse.scheduler;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

public final class CompletablePulseTaskImpl implements CompletablePulseTask {

    private final CompletableFuture<Void> future;
    private final AtomicReference<Runnable> onCancel;

    public CompletablePulseTaskImpl(CompletableFuture<Void> future) {
        this(future, null);
    }

    public CompletablePulseTaskImpl(CompletableFuture<Void> future, Runnable onCancel) {
        this.future = future;
        this.onCancel = onCancel != null ? new AtomicReference<>(onCancel) : null;
    }

    @Override
    public CompletableFuture<Void> future() {
        return future;
    }

    @Override
    public void cancel() {
        if (!future.cancel(false) || onCancel == null) return;

        Runnable callback = onCancel.getAndSet(null);
        if (callback != null) {
            callback.run();
        }
    }

    @Override
    public boolean isCancelled() {
        return future.isCancelled();
    }

}
