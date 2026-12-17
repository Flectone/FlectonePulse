package net.flectone.pulse.scheduler;

import java.util.concurrent.CompletableFuture;

/**
 * A one-shot {@link PulseTask} whose completion can be observed or awaited.
 *
 * @author TheFaser
 */
public interface CompletablePulseTask extends PulseTask {

    /**
     * The future that completes when this task finishes or fails.
     *
     * @return the completion future
     */
    CompletableFuture<Void> future();

    /**
     * Whether this task has finished (normally, exceptionally, or via cancellation).
     *
     * @return true if done
     */
    default boolean isDone() {
        return future().isDone();
    }

    /**
     * Blocks until this task completes.
     */
    default void join() {
        future().join();
    }

}
