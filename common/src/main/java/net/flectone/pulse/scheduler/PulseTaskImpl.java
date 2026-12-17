package net.flectone.pulse.scheduler;

import lombok.Builder;
import lombok.Getter;

import java.util.concurrent.atomic.AtomicLong;

@Builder
final class PulseTaskImpl implements RepeatingPulseTask {

    static final RepeatingPulseTask CANCELLED = PulseTaskImpl.builder()
            .cancelled(true)
            .build();

    @Getter
    private final Runnable action;
    @Getter
    private final boolean async;
    @Getter
    private final long sequence;

    private final long period;
    private final long taskEpoch;
    private final AtomicLong currentEpoch;
    private final Runnable onCancel;

    @Getter
    private long nextTick;
    private volatile boolean cancelled;

    boolean isRepeating() {
        return period > 0L;
    }

    void advanceTick(long currentTick) {
        long candidate = nextTick + period;
        nextTick = candidate <= currentTick ? currentTick + period : candidate;
    }

    @Override
    public long period() {
        return period;
    }

    @Override
    public void cancel() {
        cancelled = true;
        if (onCancel != null) {
            onCancel.run();
        }
    }

    @Override
    public boolean isCancelled() {
        return cancelled || taskEpoch != currentEpoch.get();
    }

}
