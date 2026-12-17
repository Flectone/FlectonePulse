package net.flectone.pulse.module.message.status.motd;

import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerServerData;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.message.status.motd.listener.MinecraftPacketMOTDListener;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.formatter.MinecraftServerStatusFormatter;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.random.RandomGenerator;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

@Singleton
public class MinecraftMOTDModule extends MotdModuleImpl {

    private final FPlayerService fPlayerService;
    private final ModuleController moduleController;
    private final ListenerRegistry listenerRegistry;
    private final MinecraftServerStatusFormatter statusUtil;

    @Inject
    public MinecraftMOTDModule(FileFacade fileFacade,
                               RandomGenerator randomGenerator,
                               SocialService socialService,
                               FPlayerService fPlayerService,
                               ModuleController moduleController,
                               ListenerRegistry listenerRegistry,
                               MinecraftServerStatusFormatter statusUtil) {
        super(fileFacade, randomGenerator, socialService);

        this.fPlayerService = fPlayerService;
        this.moduleController = moduleController;
        this.listenerRegistry = listenerRegistry;
        this.statusUtil = statusUtil;
    }

    @Override
    public void onEnable() {
        listenerRegistry.register(MinecraftPacketMOTDListener.class);
    }

    public void update(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.SERVER_DATA) return;

        User user = event.getUser();

        FPlayer fPlayer = fPlayerService.getFPlayer(user.getAddress().getAddress());
        if (moduleController.isDisabledFor(this, fPlayer)) return;

        Component motd = next(fPlayer, user);
        if (motd == null) return;

        event.markForReEncode(true);

        WrapperPlayServerServerData wrapperPlayServerServerData = new WrapperPlayServerServerData(event);
        wrapperPlayServerServerData.setMOTD(motd);
    }

    @Nullable
    public Component next(FPlayer fPlayer, User user) {
        if (moduleController.isDisabledFor(this, fPlayer)) return null;

        String nextMessage = getNextMessage(fPlayer, config().random());
        if (nextMessage == null) return null;

        return statusUtil.createMOTD(fPlayer, user, nextMessage);
    }

}
