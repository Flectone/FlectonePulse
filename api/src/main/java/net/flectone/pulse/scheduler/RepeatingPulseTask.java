package net.flectone.pulse.scheduler;

/**
 * A repeating {@link PulseTask} executed on a fixed tick interval until cancelled.
 *
 * @author TheFaser
 */
public interface RepeatingPulseTask extends PulseTask {

    /**
     * The interval in ticks between consecutive executions.
     *
     * @return the period in ticks
     */
    long period();

}
