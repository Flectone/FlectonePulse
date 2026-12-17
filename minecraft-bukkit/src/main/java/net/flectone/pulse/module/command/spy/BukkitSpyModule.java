package net.flectone.pulse.module.command.spy;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.event.Event;
import net.flectone.pulse.module.command.spy.listener.BukkitSpyListener;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleCommandController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.BukkitListenerRegistry;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.ModerationService;
import net.flectone.pulse.service.SocialService;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

@Singleton
public class BukkitSpyModule extends MinecraftSpyModule {

    private final BukkitListenerRegistry bukkitListenerRegistry;
    private final ModuleController moduleController;

    @Inject
    public BukkitSpyModule(FileFacade fileFacade,
                           SocialService socialService,
                           FPlayerService fPlayerService,
                           PermissionChecker permissionChecker,
                           BukkitListenerRegistry bukkitListenerRegistry,
                           TaskScheduler taskScheduler,
                           MessageDispatcher messageDispatcher,
                           MessagePipeline messagePipeline,
                           ModuleController moduleController,
                           ModerationService moderationService,
                           ModuleCommandController commandModuleController,
                           ProxyRegistry proxyRegistry,
                           ListenerRegistry listenerRegistry) {
        super(fileFacade, socialService, permissionChecker, messageDispatcher, messagePipeline, moduleController, moderationService, commandModuleController, proxyRegistry, listenerRegistry, taskScheduler, fPlayerService);

        this.bukkitListenerRegistry = bukkitListenerRegistry;
        this.moduleController = moduleController;
    }

    @Override
    public void onEnable() {
        super.onEnable();

        bukkitListenerRegistry.register(BukkitSpyListener.class, Event.Priority.NORMAL);
    }

    @Override
    public void checkChat(@NonNull UUID player, @Nullable String message, @NonNull List<UUID> receivers) {
        if (moduleController.isEnable(ModuleName.MESSAGE_CHAT)) return;

        super.checkChat(player, message, receivers);
    }
}
