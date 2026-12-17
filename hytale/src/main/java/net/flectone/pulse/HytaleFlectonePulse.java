package net.flectone.pulse;

import com.alessiodp.libby.logging.LogLevel;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Singleton;
import com.google.inject.Stage;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.HytaleServer;
import lombok.Getter;
import net.flectone.pulse.constant.HookType;
import net.flectone.pulse.exception.InjectorNotInitializedException;
import net.flectone.pulse.exception.ReloadException;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.platform.adapter.HytaleLogAdapter;
import net.flectone.pulse.platform.render.HytaleHudService;
import net.flectone.pulse.model.entity.HytaleHeadText;
import net.flectone.pulse.resolver.HytaleLibraryResolver;
import net.flectone.pulse.resolver.LibraryResolver;
import net.flectone.pulse.scheduler.TaskScheduler;
import org.jspecify.annotations.NonNull;

import java.nio.file.Path;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Getter
@Singleton
public class HytaleFlectonePulse implements FlectonePulse {

    private final Supplier<HytaleFlectonePulseLoader> loader;
    private final Path projectPath;

    private FLogger fLogger;
    private Injector injector;
    private FileFacade fileFacade;
    private ScheduledFuture<?> tickTask;

    public HytaleFlectonePulse(Supplier<HytaleFlectonePulseLoader> loader) {
        this.loader = loader;
        this.projectPath = loader.get().getFile().getParent().resolve("FlectonePulse");
    }

    @Override
    public void onLoad() {
        // register the entity marker before the worlds create their entity stores
        HytaleHeadText.getComponentType();

        // initialize custom logger
        HytaleLogger hytaleLogger = getLoader().getLogger();
        fLogger = new FLogger(new HytaleLogAdapter(hytaleLogger), () -> fileFacade);
        fLogger.logEnabling();

        // set up library resolver for dependency loading
        LibraryResolver libraryResolver = new HytaleLibraryResolver(fLogger, projectPath);
        libraryResolver.resolveRepositories();

        try {
            libraryResolver.loadLibraries();
        } catch (RuntimeException e) {
            if (e.getMessage() != null && e.getMessage().contains("Failed to download library")) {
                fLogger.log(LogLevel.ERROR, "\n\n====================\n A problem occurred while downloading the libraries, perhaps you do not have access to repository. \n Try downloading the libraries manually from https://flectone.net/files/r/FlectonePulse-libraries.zip and extract them into FlectonePulse folder \n====================\n");
            }

            throw e;
        }


        try {
            // create guice injector for dependency injection
            injector = Guice.createInjector(Stage.PRODUCTION, new HytaleInjector(this, projectPath, libraryResolver, fLogger));
            fileFacade = injector.getInstance(FileFacade.class);
        } catch (Exception e) {
            throwInitException(e);
        }
    }

    @Override
    public void onEnable() {
        if (!isReady()) return;

        // get scheduler
        TaskScheduler taskScheduler = injector.getInstance(TaskScheduler.class);

        // create executor
        taskScheduler.start();

        // update tick
        tickTask = HytaleServer.get().getTaskScheduler().scheduleWithFixedDelay(taskScheduler::onTick, 50L, 50L, TimeUnit.MILLISECONDS);

        get(FlectonePulseAPIImpl.class).onEnable();
    }

    @Override
    public void onDisable() {
        if (!isReady()) return;

        if (tickTask != null) {
            tickTask.cancel(false);
            tickTask = null;
        }

        get(FlectonePulseAPIImpl.class).onDisable();
    }

    @Override
    public void hook(HookType type, Object... args) {
        if (type == HookType.CLOSE_UIS && isReady()) {
            injector.getInstance(HytaleHudService.class).clearAll();
        }
    }

    public @NonNull HytaleFlectonePulseLoader getLoader() {
        return loader.get();
    }

    @Override
    public <T> T get(Class<T> type) {
        if (!isReady()) {
            throw new InjectorNotInitializedException();
        }

        return injector.getInstance(type);
    }

    @Override
    public boolean isReady() {
        return injector != null;
    }

    @Override
    public void reload() throws ReloadException {
        if (!isReady()) return;

        get(FlectonePulseAPIImpl.class).reload();
    }

}

