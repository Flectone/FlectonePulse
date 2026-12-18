package net.flectone.pulse.module.command.poll;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.file.FilePathProvider;
import net.flectone.pulse.file.FileWriter;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.command.poll.builder.MinecraftDialogPollBuilder;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleCommandController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.CommandParserProvider;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.platform.sender.ProxySender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;

@Singleton
public class MinecraftPollModule extends PollModuleImpl {

    private final ModuleCommandController commandModuleController;
    private final MinecraftPacketProvider packetProvider;
    private final LazyInstance<MinecraftDialogPollBuilder> dialogPollBuilder;

    @Inject
    public MinecraftPollModule(FileFacade fileFacade,
                               FilePathProvider filePathProvider,
                               FileWriter fileWriter,
                               FPlayerService fPlayerService,
                               ProxySender proxySender,
                               TaskScheduler taskScheduler,
                               CommandParserProvider commandParserProvider,
                               MessagePipeline messagePipeline,
                               MessageDispatcher messageDispatcher,
                               ModuleController moduleController,
                               ModuleCommandController commandModuleController,
                               FLogger fLogger,
                               MinecraftPacketProvider packetProvider,
                               LazyInstance<MinecraftDialogPollBuilder> dialogPollBuilder,
                               ListenerRegistry listenerRegistry,
                               ProxyRegistry proxyRegistry,
                               SocialService socialService,
                               Gson gson) {
        super(fileFacade, filePathProvider, fileWriter, fPlayerService, proxySender, taskScheduler, commandParserProvider, messagePipeline, messageDispatcher, moduleController, commandModuleController, fLogger, proxyRegistry, listenerRegistry, socialService, gson);

        this.commandModuleController = commandModuleController;
        this.packetProvider = packetProvider;
        this.dialogPollBuilder = dialogPollBuilder;
    }

    @Override
    public void onEnable() {
        super.onEnable();

        if (config().enableGui() && packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_21_6)) {
            commandModuleController.registerSubCommand(this, config().subCommandGui(), commandBuilder -> commandBuilder
                    .permission(permission().create().name())
                    .handler(commandContext -> dialogPollBuilder.get().openDialog(commandContext.sender()))
            );
        }

    }

}