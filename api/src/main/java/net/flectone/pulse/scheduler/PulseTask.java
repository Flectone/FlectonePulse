package net.flectone.pulse.scheduler;

/**
 * Base handle for any task created by {@link TaskScheduler}.
 *
 * @author TheFaser
 */
public interface PulseTask {

    /**
     * Cancels this task so it will not run (or will not run again if repeating).
     */
    void cancel();

    /**
     * Whether this task has been cancelled.
     *
     * @return true if cancelled
     */
    boolean isCancelled();

}
