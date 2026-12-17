package net.flectone.pulse;

import com.alessiodp.libby.logging.LogLevel;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Singleton;
import com.google.inject.Stage;
import com.mojang.brigadier.tree.CommandNode;
import io.netty.channel.ChannelPipeline;
import lombok.Getter;
import lombok.Setter;
import net.flectone.pulse.constant.HookType;
import net.flectone.pulse.exception.InjectorNotInitializedException;
import net.flectone.pulse.exception.ReloadException;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.integration.simplevoice.MinecraftSimpleVoiceModule;
import net.flectone.pulse.platform.adapter.NeoForgeLogAdapter;
import net.flectone.pulse.platform.adapter.NeoForgePacketEventsAdapter;
import net.flectone.pulse.platform.controller.MinecraftDialogController;
import net.flectone.pulse.platform.controller.MinecraftInventoryController;
import net.flectone.pulse.resolver.LibraryResolver;
import net.flectone.pulse.resolver.NeoForgeLibraryResolver;
import net.flectone.pulse.resolver.ReflectionResolver;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

@Getter
@Singleton
public class NeoForgeFlectonePulse implements FlectonePulse {

    @Setter
    private MinecraftServer minecraftServer;

    private final Supplier<NeoForgeFlectonePulseLoader> loader;

    private FLogger fLogger;
    private LibraryResolver libraryResolver;
    private NeoForgePacketEventsAdapter packetEventsAdapter;
    private Injector injector;
    private FileFacade fileFacade;

    private MinecraftSimpleVoiceModule simpleVoiceModule;

    public NeoForgeFlectonePulse(Supplier<NeoForgeFlectonePulseLoader> loader) {
        this.loader = loader;
    }

    @Override
    public void onLoad() {
        // initialize custom logger
        Logger logger = LoggerFactory.getLogger(BuildConfig.PROJECT_MOD_ID);
        fLogger = new FLogger(new NeoForgeLogAdapter(logger), () -> fileFacade);
        fLogger.logEnabling();

        // set up library resolver for dependency loading
        libraryResolver = new NeoForgeLibraryResolver(fLogger);
        libraryResolver.resolveRepositories();

        try {
            libraryResolver.loadLibraries();
        } catch (RuntimeException e) {
            if (e.getMessage() != null && e.getMessage().contains("Failed to download library")) {
                fLogger.log(LogLevel.ERROR, "\n\n====================\n A problem occurred while downloading the libraries, perhaps you do not have access to repository. \n Try downloading the libraries manually from https://flectone.net/files/r/FlectonePulse-libraries.zip and extract them into FlectonePulse folder \n====================\n");
            }

            throw e;
        }

        // load PacketEvents
        packetEventsAdapter = new NeoForgePacketEventsAdapter();
        packetEventsAdapter.load();

        try {
            // create guice injector for dependency injection
            injector = Guice.createInjector(Stage.PRODUCTION, new NeoForgeInjector(this, packetEventsAdapter, libraryResolver, fLogger));
            fileFacade = injector.getInstance(FileFacade.class);
        } catch (Exception e) {
            throwInitException(e);
        }
    }

    @Override
    public void onEnable() {
        if (!isReady()) return;

        removeDefaultNeoForgeCommands();

        // get scheduler
        TaskScheduler taskScheduler = get(TaskScheduler.class);

        // create executor
        taskScheduler.start();

        // update tick
        NeoForge.EVENT_BUS.addListener(ServerTickEvent.Pre.class, _ -> taskScheduler.onTick());

        injector.getInstance(FlectonePulseAPIImpl.class).onEnable();
    }

    private void removeDefaultNeoForgeCommands() {
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, event -> {
            CommandNode<CommandSourceStack> root = event.getDispatcher().getRoot();
            Set<String> commands = injector.getInstance(FileFacade.class).config().internal().vanillaCommandsToRemove();
            if (commands.isEmpty()) return;

            ReflectionResolver reflectionResolver = injector.getInstance(ReflectionResolver.class);
            Map<?, ?> children = getCommandNodeMap(reflectionResolver, root, "children");
            Map<?, ?> literals = getCommandNodeMap(reflectionResolver, root, "literals");

            for (String command : commands) {
                if (children != null) {
                    children.remove(command);
                } else {
                    root.getChildren().removeIf(node -> node.getName().equals(command));
                }

                if (literals != null) {
                    literals.remove(command);
                }
            }
        });
    }

    private @Nullable Map<?, ?> getCommandNodeMap(ReflectionResolver reflectionResolver,
                                                  CommandNode<CommandSourceStack> root,
                                                  String fieldName) {
        try {
            Field field = CommandNode.class.getDeclaredField(fieldName);
            field.setAccessible(true);

            MethodHandle getter = reflectionResolver.unreflect(lookup -> lookup.unreflectGetter(field));
            if (getter == null) return null;

            return (Map<?, ?>) getter.invoke(root);
        } catch (Throwable e) {
            fLogger.warning("Failed to access Brigadier CommandNode.%s: %s", fieldName, e.getMessage());
            return null;
        }
    }

    @Override
    public void onDisable() {
        if (!isReady()) {
            hook(HookType.TERMINATE_FAILED_PACKET_ADAPTER);
            return;
        }

        get(FlectonePulseAPIImpl.class).onDisable();
    }

    @Override
    public void reload() throws ReloadException {
        if (!isReady()) return;

        get(FlectonePulseAPIImpl.class).reload();
    }

    @Override
    public @NonNull NeoForgeFlectonePulseLoader getLoader() {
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
    public void hook(HookType type, Object... args) {
        try {
            switch (type) {
                case CONFIGURE_SERIALIZATION -> {
                    if (packetEventsAdapter != null) packetEventsAdapter.configureSerialization((ChannelPipeline) args[0], (PacketFlow) args[1]);
                }
                case PRE_NEW_PLAYER_PLACE -> {
                    if (packetEventsAdapter != null) packetEventsAdapter.preNewPlayerPlace((Connection) args[0], (ServerPlayer) args[1]);
                }
                case ON_PLAYER_LOGIN -> {
                    if (packetEventsAdapter != null) packetEventsAdapter.onPlayerLogin((Connection) args[0], (ServerPlayer) args[1]);
                }
                case POST_RESPAWN -> {
                    if (packetEventsAdapter != null) packetEventsAdapter.postRespawn((CallbackInfoReturnable<ServerPlayer>) args[0]);
                }
                case INIT_PACKET_ADAPTER -> {
                    if (packetEventsAdapter != null) packetEventsAdapter.init();
                }
                case TERMINATE_FAILED_PACKET_ADAPTER -> {
                    if (packetEventsAdapter != null) packetEventsAdapter.terminateFailed();
                }
                case TERMINATE_PACKET_ADAPTER -> {
                    if (packetEventsAdapter != null) packetEventsAdapter.terminate();
                }
                case CLOSE_UIS -> {
                    injector.getInstance(MinecraftInventoryController.class).closeAll();
                    injector.getInstance(MinecraftDialogController.class).closeAll();
                }
                case SIMPLEVOICE_ENTITY_SOUND_PACKET -> getSimpleVoiceModule().onEntitySoundPacketEvent(args[0]);
                case SIMPLEVOICE_MICROPHONE_PACKET -> getSimpleVoiceModule().onMicrophonePacketEvent(args[0]);
            }
        } catch (ClassCastException | ArrayIndexOutOfBoundsException e) {
            fLogger.warning("Hook %s type called with invalid arguments: %s", type, e.getMessage());
        }
    }

    private MinecraftSimpleVoiceModule getSimpleVoiceModule() {
        if (simpleVoiceModule == null) {
            simpleVoiceModule = injector.getInstance(MinecraftSimpleVoiceModule.class);
        }

        return simpleVoiceModule;
    }

}
