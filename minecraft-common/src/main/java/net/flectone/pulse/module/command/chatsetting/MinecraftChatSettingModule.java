package net.flectone.pulse.module.command.chatsetting;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.command.chatsetting.builder.MenuBuilder;
import net.flectone.pulse.module.command.chatsetting.builder.MinecraftDialogMenuBuilder;
import net.flectone.pulse.module.command.chatsetting.builder.MinecraftInventoryMenuBuilder;
import net.flectone.pulse.module.command.chatsetting.model.SubMenuItem;
import net.flectone.pulse.module.integration.IntegrationModule;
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
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

@Singleton
public class MinecraftChatSettingModule extends ChatsettingModuleImpl {

    private final LazyInstance<MinecraftDialogMenuBuilder> dialogMenuBuilder;
    private final LazyInstance<MinecraftInventoryMenuBuilder> inventoryMenuBuilder;
    private final LazyInstance<IntegrationModule> integrationModule;
    private final MinecraftPacketProvider packetProvider;

    private final MenuBuilder menuBuilder = new MenuBuilder() {
        @Override
        public void open(FPlayer fPlayer, UUID fTargetUUID) {
            resolveMenuBuilder(fPlayer).open(fPlayer, fTargetUUID);
        }

        @Override
        public void openSubMenu(FPlayer fPlayer,
                                UUID fTargetUUID,
                                Component header,
                                Runnable closeConsumer,
                                List<SubMenuItem> items,
                                Function<SubMenuItem, String> getItemMessage,
                                Consumer<SubMenuItem> onSelect,
                                @Nullable String id) {
            resolveMenuBuilder(fPlayer).openSubMenu(fPlayer, fTargetUUID, header, closeConsumer, items, getItemMessage, onSelect, id);
        }
    };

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
                                      LazyInstance<IntegrationModule> integrationModule,
                                      MinecraftPacketProvider packetProvider,
                                      ListenerRegistry listenerRegistry) {
        super(fileFacade, fPlayerService, socialService, permissionChecker, commandParserProvider, proxySender, proxyRegistry, soundPlayer, taskScheduler, moduleController, commandModuleController, listenerRegistry);

        this.dialogMenuBuilder = dialogMenuBuilder;
        this.inventoryMenuBuilder = inventoryMenuBuilder;
        this.integrationModule = integrationModule;
        this.packetProvider = packetProvider;
    }

    @Override
    public MenuBuilder getMenuBuilder() {
        return menuBuilder;
    }

    private MenuBuilder resolveMenuBuilder(FPlayer fPlayer) {
        if (config().modern().enable() && packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_21_6) && !integrationModule.get().isBedrockPlayer(fPlayer)) {
            User user = packetProvider.getUser(fPlayer);
            if (user != null && user.getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_21_6)) {
                return dialogMenuBuilder.get();
            }
        }

        return inventoryMenuBuilder.get();
    }

}