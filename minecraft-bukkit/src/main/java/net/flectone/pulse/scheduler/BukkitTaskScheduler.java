package net.flectone.pulse.scheduler;

import com.github.Anon8281.universalScheduler.scheduling.tasks.MyScheduledTask;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.resolver.ReflectionResolver;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.util.LazyInstance;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

@Singleton
public class BukkitTaskScheduler extends TaskSchedulerImpl {

    private final com.github.Anon8281.universalScheduler.scheduling.schedulers.TaskScheduler taskScheduler;
    private final LazyInstance<FPlayerService> fPlayerService;
    private final LazyInstance<PlatformPlayerAdapter> platformPlayerAdapter;
    private final ReflectionResolver reflectionResolver;
    private final Plugin plugin;

    private final @Nullable MethodHandle isOwnedByCurrentRegionMethod;
    private final @Nullable MethodHandle getSchedulerMethod;
    private final @Nullable MethodHandle entitySchedulerRunMethod;
    private final @Nullable MethodHandle scheduledTaskCancelMethod;

    @Inject
    public BukkitTaskScheduler(FLogger logger,
                               com.github.Anon8281.universalScheduler.scheduling.schedulers.TaskScheduler taskScheduler,
                               LazyInstance<FPlayerService> fPlayerService,
                               LazyInstance<PlatformPlayerAdapter> platformPlayerAdapter,
                               LazyInstance<FileFacade> fileFacade,
                               ReflectionResolver reflectionResolver,
                               Plugin plugin) {
        super(logger, fPlayerService, fileFacade);

        this.taskScheduler = taskScheduler;
        this.fPlayerService = fPlayerService;
        this.platformPlayerAdapter = platformPlayerAdapter;
        this.reflectionResolver = reflectionResolver;
        this.plugin = plugin;

        if (reflectionResolver.isFolia()) {
            this.isOwnedByCurrentRegionMethod = reflectionResolver.unreflectMethod(Bukkit.class, "isOwnedByCurrentRegion", Entity.class);
            this.getSchedulerMethod = reflectionResolver.unreflectMethod(Entity.class, "getScheduler");
            this.entitySchedulerRunMethod = this.getSchedulerMethod != null
                    ? reflectionResolver.unreflectMethod(this.getSchedulerMethod.type().returnType(), "run", Plugin.class, Consumer.class, Runnable.class)
                    : null;
            this.scheduledTaskCancelMethod = this.entitySchedulerRunMethod != null
                    ? reflectionResolver.unreflectMethod(this.entitySchedulerRunMethod.type().returnType(), "cancel")
                    : null;
        } else {
            this.isOwnedByCurrentRegionMethod = null;
            this.getSchedulerMethod = null;
            this.entitySchedulerRunMethod = null;
            this.scheduledTaskCancelMethod = null;
        }
    }

    public boolean isOwnedByCurrentRegion(Entity entity) {
        if (isOwnedByCurrentRegionMethod == null) return false;

        try {
            return (boolean) isOwnedByCurrentRegionMethod.invoke(entity);
        } catch (Throwable _) {
            return false;
        }
    }

    public @Nullable Runnable scheduleEntityTask(Entity entity, Runnable task, Runnable retired) {
        if (getSchedulerMethod != null && entitySchedulerRunMethod != null) {
            try {
                Object entityScheduler = getSchedulerMethod.invoke(entity);
                Consumer<Object> consumer = _ -> task.run();
                Object scheduledTask = entitySchedulerRunMethod.invoke(entityScheduler, plugin, consumer, retired);
                if (scheduledTask == null) {
                    return null;
                }

                return () -> cancelScheduledTask(scheduledTask);
            } catch (Throwable _) {
                // fallback to UniversalScheduler
            }
        }

        MyScheduledTask myScheduledTask = taskScheduler.runTask(entity, task);
        return myScheduledTask != null ? myScheduledTask::cancel : null;
    }

    @Override
    public CompletablePulseTask runRegion(FPlayer fPlayer, SchedulerRunnable runnable) {
        if (isDisabled()) return runImmediately(runnable);

        if (!reflectionResolver.isFolia()) {
            return runAsync(runnable);
        }

        Object entity = platformPlayerAdapter.get().convertToPlatformPlayer(convertUnknownFPlayer(fPlayer));
        if (!(entity instanceof Entity bukkitEntity) || !bukkitEntity.isValid()) {
            return cancelledTask();
        }

        if (isOwnedByCurrentRegion(bukkitEntity)) {
            return runImmediately(runnable);
        }

        CompletableFuture<Void> completableFuture = new CompletableFuture<>();
        Runnable wrapped = wrapExceptionRunnable(runnable, completableFuture);
        Runnable cancelHandle = scheduleEntityTask(bukkitEntity, wrapped, () -> completableFuture.cancel(false));
        if (cancelHandle == null) {
            completableFuture.cancel(false);
            return new CompletablePulseTaskImpl(completableFuture);
        }

        return new CompletablePulseTaskImpl(completableFuture, cancelHandle);
    }

    private CompletablePulseTask cancelledTask() {
        CompletableFuture<Void> completableFuture = new CompletableFuture<>();
        completableFuture.cancel(false);
        return new CompletablePulseTaskImpl(completableFuture);
    }

    private void cancelScheduledTask(Object scheduledTask) {
        if (scheduledTaskCancelMethod == null) return;

        try {
            scheduledTaskCancelMethod.invoke(scheduledTask);
        } catch (Throwable _) {
            // nothing
        }
    }

    private FPlayer convertUnknownFPlayer(FPlayer fPlayer) {
        return fPlayer.isUnknown() || fPlayer.isConsole() ? fPlayerService.get().getRandomFPlayer() : fPlayer;
    }

}