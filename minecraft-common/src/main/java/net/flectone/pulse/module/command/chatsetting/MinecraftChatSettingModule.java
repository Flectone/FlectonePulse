package net.flectone.pulse.module.command.chatsetting;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.module.command.chatsetting.builder.MenuBuilder;
import net.flectone.pulse.module.command.chatsetting.builder.MinecraftDialogMenuBuilder;
import net.flectone.pulse.module.command.chatsetting.builder.MinecraftInventoryMenuBuilder;
import net.flectone.pulse.platform.controller.ModuleCommandController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.CommandParserProvider;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.platform.sender.ProxySender;
import net.flectone.pulse.platform.sender.SoundPlayer;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;

@Singleton
public class MinecraftChatSettingModule extends ChatsettingModuleImpl {

    private final LazyInstance<MinecraftDialogMenuBuilder> dialogMenuBuilder;
    private final LazyInstance<MinecraftInventoryMenuBuilder> inventoryMenuBuilder;
    private final MinecraftPacketProvider packetProvider;

    @Inject
    public MinecraftChatSettingModule(FileFacade fileFacade,
                                      FPlayerService fPlayerService,
                                      SocialService socialService,
                                      PermissionChecker permissionChecker,
                                      CommandParserProvider commandParserProvider,
                                      ProxySender proxySender,
                                      ProxyRegistry proxyRegistry,
                                      SoundPlayer soundPlayer,
                                      TaskScheduler taskScheduler,
                                      ModuleController moduleController,
                                      ModuleCommandController commandModuleController,
                                      LazyInstance<MinecraftDialogMenuBuilder> dialogMenuBuilder,
                                      LazyInstance<MinecraftInventoryMenuBuilder> inventoryMenuBuilder,
                                      MinecraftPacketProvider packetProvider,
                                      ListenerRegistry listenerRegistry) {
        super(fileFacade, fPlayerService, socialService, permissionChecker, commandParserProvider, proxySender, proxyRegistry, soundPlayer, taskScheduler, moduleController, commandModuleController, listenerRegistry);

        this.dialogMenuBuilder = dialogMenuBuilder;
        this.inventoryMenuBuilder = inventoryMenuBuilder;
        this.packetProvider = packetProvider;
    }


    @Override
    public MenuBuilder getMenuBuilder() {
        return config().modern().enable() && packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_21_6)
                ? dialogMenuBuilder.get()
                : inventoryMenuBuilder.get();
    }


}