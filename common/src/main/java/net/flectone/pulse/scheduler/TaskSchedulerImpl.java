package net.flectone.pulse.scheduler;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.Getter;
import net.flectone.pulse.FlectonePulseAPI;
import net.flectone.pulse.config.Config;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.util.LazyInstance;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@Singleton
public class TaskSchedulerImpl implements TaskScheduler {

    private static final String THREAD_PREFIX = "FlectonePulse Thread #";

    private final AtomicLong currentTick = new AtomicLong(0L);
    private final AtomicLong taskSequence = new AtomicLong(0L);
    private final AtomicLong epoch = new AtomicLong(0L);
    private final PriorityBlockingQueue<PulseTaskImpl> taskQueue = new PriorityBlockingQueue<>(16, Comparator
            .comparingLong(PulseTaskImpl::getNextTick)
            .thenComparingLong(PulseTaskImpl::getSequence)
    );
    private final Map<ModuleName, CompletableFuture<Void>> moduleChains = new ConcurrentHashMap<>();

    private final FLogger fLogger;
    private final LazyInstance<FPlayerService> fPlayerService;
    private final LazyInstance<FileFacade> fileFacade;

    @Getter
    private ExecutorService executorService;
    private Config.Executor config;

    private volatile boolean disabled = false;

    @Inject
    public TaskSchedulerImpl(FLogger fLogger,
                             LazyInstance<FPlayerService> fPlayerService,
                             LazyInstance<FileFacade> fileFacade) {
        this.fLogger = fLogger;
        this.fPlayerService = fPlayerService;
        this.fileFacade = fileFacade;
    }

    @Override
    public void reload() {
        processTasks(currentTick.get());
        cancelPendingTasks();
    }

    @Override
    public void start() {
        disabled = false;
        executorService = createExecutorService();
    }

    @Override
    public void shutdown() {
        disabled = true;

        ExecutorService currentExecutorService = executorService;
        if (currentExecutorService == null) {
            cancelPendingTasks();
            return;
        }

        processTasks(currentTick.get());

        currentExecutorService.shutdown();

        try {
            long timeout = config != null ? config.shutdownTimeout().duration() : 5L;
            TimeUnit timeUnit = config != null ? config.shutdownTimeout().timeUnit() : TimeUnit.SECONDS;
            if (!currentExecutorService.awaitTermination(timeout, timeUnit)) {
                currentExecutorService.shutdownNow();
            }
        } catch (InterruptedException e) {
            fLogger.warning(e);
            currentExecutorService.shutdownNow();
            Thread.currentThread().interrupt();
        } finally {
            cancelPendingTasks();
        }
    }

    @Override
    public long getCurrentTick() {
        return currentTick.get();
    }

    @Override
    public CompletablePulseTask runAsync(SchedulerRunnable runnable) {
        if (isDisabled() || isAsyncThread()) return runImmediately(runnable);

        CompletableFuture<Void> future = new CompletableFuture<>();
        submitToExecutor(wrapExceptionRunnable(runnable, future), true);
        return new CompletablePulseTaskImpl(future);
    }

    @Override
    public CompletablePulseTask runAsync(ModuleName moduleName, SchedulerRunnable runnable) {
        if (isDisabled()) return runImmediately(runnable);

        CompletableFuture<Void> future = moduleChains.compute(moduleName, (_, chain) -> {
            CompletableFuture<Void> next = new CompletableFuture<>();
            Runnable task = wrapExceptionRunnable(runnable, next);

            if (chain == null || chain.isDone()) {
                submitToExecutor(task, true);
            } else {
                chain.whenComplete((_, _) -> submitToExecutor(task, true));
            }

            return next;
        });

        return new CompletablePulseTaskImpl(future);
    }

    @Override
    public CompletablePulseTask runAsyncLater(SchedulerRunnable runnable) {
        return runAsyncLater(runnable, 20L);
    }

    @Override
    public CompletablePulseTask runAsyncLater(SchedulerRunnable runnable, long delay) {
        if (isDisabled()) return runImmediately(runnable);

        return scheduleCompletableTask(runnable, delay, true);
    }

    @Override
    public RepeatingPulseTask runAsyncTimer(SchedulerRunnable runnable, long period) {
        return runAsyncTimer(runnable, 5L, period);
    }

    @Override
    public RepeatingPulseTask runAsyncTimer(SchedulerRunnable runnable, long delay, long period) {
        if (isDisabled()) return PulseTaskImpl.CANCELLED;

        return scheduleRepeatingTask(runnable, delay, period, true);
    }

    @Override
    public CompletablePulseTask runSync(SchedulerRunnable runnable) {
        if (isDisabled()) return runImmediately(runnable);

        return scheduleCompletableTask(runnable, 0L, false);
    }

    @Override
    public CompletablePulseTask runSyncLater(SchedulerRunnable runnable, long delay) {
        if (isDisabled()) return runImmediately(runnable);

        return scheduleCompletableTask(runnable, delay, false);
    }

    @Override
    public RepeatingPulseTask runSyncTimer(SchedulerRunnable runnable, long period) {
        return runSyncTimer(runnable, 5L, period);
    }

    @Override
    public RepeatingPulseTask runSyncTimer(SchedulerRunnable runnable, long delay, long period) {
        if (isDisabled()) return PulseTaskImpl.CANCELLED;

        return scheduleRepeatingTask(runnable, delay, period, false);
    }

    @Override
    public CompletablePulseTask runRegion(FPlayer fPlayer, SchedulerRunnable runnable) {
        return runAsync(runnable);
    }

    @Override
    public RepeatingPulseTask runPlayerAsyncTimer(Consumer<FPlayer> fPlayerConsumer, long period) {
        return runPlayerAsyncTimer(fPlayerConsumer, 5L, period);
    }

    @Override
    public RepeatingPulseTask runPlayerAsyncTimer(Consumer<FPlayer> fPlayerConsumer, long delay, long period) {
        return runAsyncTimer(() -> fPlayerService.get().getPlatformFPlayers().forEach(fPlayerConsumer), delay, period);
    }

    @Override
    public <T> T await(CompletableFuture<T> future, T fallback, Duration timeout, String description) {
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException _) {
            future.cancel(false);

            fLogger.warning("%s did not answer within %s ms, continuing without it", description, timeout.toMillis());
        } catch (ExecutionException e) {
            fLogger.warning("%s failed", e.getCause(), description);
        } catch (CancellationException _) {
            // someone else gave up on the same task first
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }

        return fallback;
    }

    @Override
    public CompletablePulseTask runImmediately(SchedulerRunnable runnable) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        runSafely(runnable, future);
        return new CompletablePulseTaskImpl(future);
    }

    @Override
    public boolean isDisabled() {
        return disabled || FlectonePulseAPI.isDisabling() || executorService == null || executorService.isShutdown();
    }

    @Override
    public void onTick() {
        processTasks(currentTick.getAndIncrement());
    }

    protected Runnable wrapExceptionRunnable(SchedulerRunnable runnable, CompletableFuture<Void> future) {
        return () -> {
            if (future.isCancelled()) return;

            runSafely(runnable, future);
        };
    }

    private void runSafely(SchedulerRunnable runnable) {
        try {
            runnable.run();
        } catch (Exception e) {
            fLogger.warning("Task execution failed:", e);
        }
    }

    private void runSafely(SchedulerRunnable runnable, CompletableFuture<Void> future) {
        try {
            runnable.run();
            future.complete(null);
        } catch (Exception e) {
            fLogger.warning("Task execution failed:", e);
            future.completeExceptionally(e);
        } finally {
            if (!future.isDone()) {
                future.cancel(false);
            }
        }
    }

    private CompletablePulseTask scheduleCompletableTask(SchedulerRunnable runnable, long delay, boolean async) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        PulseTaskImpl task = PulseTaskImpl.builder()
                .action(wrapExceptionRunnable(runnable, future))
                .nextTick(currentTick.get() + Math.max(0L, delay))
                .async(async)
                .sequence(taskSequence.getAndIncrement())
                .taskEpoch(epoch.get())
                .currentEpoch(epoch)
                .onCancel(() -> future.cancel(false))
                .build();

        taskQueue.offer(task);

        return new CompletablePulseTaskImpl(future, task::cancel);
    }

    private RepeatingPulseTask scheduleRepeatingTask(SchedulerRunnable runnable, long delay, long period, boolean async) {
        PulseTaskImpl task = PulseTaskImpl.builder()
                .action(() -> runSafely(runnable))
                .nextTick(currentTick.get() + Math.max(0L, delay))
                .period(Math.max(1L, period))
                .async(async)
                .sequence(taskSequence.getAndIncrement())
                .taskEpoch(epoch.get())
                .currentEpoch(epoch)
                .build();

        taskQueue.offer(task);

        return task;
    }

    private void cancelPendingTasks() {
        epoch.incrementAndGet();

        PulseTaskImpl task;
        while ((task = taskQueue.poll()) != null) {
            task.cancel();
        }
    }

    private void processTasks(long tick) {
        List<PulseTaskImpl> syncTasks = null;

        PulseTaskImpl head;
        while ((head = taskQueue.peek()) != null && head.getNextTick() <= tick) {
            PulseTaskImpl task = taskQueue.poll();
            if (task == null) continue;
            if (task.isCancelled()) {
                task.cancel();
                continue;
            }

            if (task.isAsync()) {
                if (!submitToExecutor(() -> executeAsyncTask(task), false)) {
                    task.cancel();
                }
            } else {
                if (syncTasks == null) {
                    syncTasks = new ArrayList<>();
                }

                syncTasks.add(task);
            }
        }

        if (syncTasks != null) {
            syncTasks.forEach(this::executeSyncTask);
        }
    }

    private void executeSyncTask(PulseTaskImpl task) {
        if (task.isCancelled()) {
            task.cancel();
            return;
        }

        executeTask(task);
    }

    private void executeAsyncTask(PulseTaskImpl task) {
        if (task.isCancelled()) {
            task.cancel();
            return;
        }

        executeTask(task);
    }

    private void executeTask(PulseTaskImpl task) {
        try {
            task.getAction().run();
        } finally {
            if (task.isRepeating() && !task.isCancelled() && !isDisabled()) {
                task.advanceTick(currentTick.get());
                taskQueue.offer(task);
            }
        }
    }

    private boolean submitToExecutor(Runnable runnable, boolean fallbackToCurrentThread) {
        ExecutorService currentExecutorService = executorService;
        if (currentExecutorService == null || currentExecutorService.isShutdown()) {
            if (fallbackToCurrentThread) {
                runnable.run();
                return true;
            }
            return false;
        }

        try {
            currentExecutorService.execute(runnable);
            return true;
        } catch (RejectedExecutionException _) {
            if (fallbackToCurrentThread) {
                runnable.run();
                return true;
            }
            return false;
        }
    }

    private boolean isAsyncThread() {
        return Thread.currentThread().getName().startsWith(THREAD_PREFIX);
    }

    private ExecutorService createExecutorService() {
        config = fileFacade.get().config().executor();

        ThreadFactory factory = Thread.ofPlatform()
                .name(THREAD_PREFIX, 0L)
                .uncaughtExceptionHandler((_, throwable) -> fLogger.warning("Task execution failed:", throwable))
                .factory();

        ThreadPoolExecutor threadPoolExecutor = new ThreadPoolExecutor(
                config.minPoolSize(),
                config.maxPoolSize() == -1 ? Integer.MAX_VALUE : config.maxPoolSize(),
                config.keepAlive().duration(), config.keepAlive().timeUnit(),
                config.workQueue() == Config.Executor.WorkQueue.SYNCHRONOUS ? new SynchronousQueue<>() : new LinkedBlockingQueue<>(),
                factory,
                (runnable, _) -> {
                    if (!isDisabled()) {
                        fLogger.warning("Executor overloaded, increase 'max_pool_size' or switch 'work_queue' to 'LINKED_BLOCKING' in config.yml. Running in current thread...");
                    }

                    runnable.run();
                }
        );

        threadPoolExecutor.allowCoreThreadTimeOut(config.allowCoreThreadTimeout());

        return threadPoolExecutor;
    }

}
