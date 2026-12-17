package net.flectone.pulse.platform.render;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerBossBar;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.BossBar;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.sender.MinecraftPacketSender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.kyori.adventure.text.Component;

import java.util.UUID;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftBossBarRender implements BossBarRender {

    private final MinecraftPacketSender packetSender;
    private final MinecraftPacketProvider packetProvider;
    private final TaskScheduler taskScheduler;

    @Override
    public void render(FPlayer fPlayer, Component component, BossBar bossBar) {
        if (packetProvider.getServerVersion().isOlderThan(ServerVersion.V_1_9)) return;

        UUID bossBarUUID = UUID.randomUUID();

        WrapperPlayServerBossBar addWrapper = new WrapperPlayServerBossBar(bossBarUUID, WrapperPlayServerBossBar.Action.ADD);

        addWrapper.setTitle(component);
        addWrapper.setHealth(bossBar.health());
        addWrapper.setOverlay(bossBar.overlay());
        addWrapper.setColor(bossBar.color());
        addWrapper.setFlags(bossBar.flags());

        packetSender.send(fPlayer, addWrapper);

        taskScheduler.runAsyncLater(() -> {
            WrapperPlayServerBossBar removeWrapper = new WrapperPlayServerBossBar(bossBarUUID, WrapperPlayServerBossBar.Action.REMOVE);
            packetSender.send(fPlayer, removeWrapper);

        }, bossBar.duration());
    }

}
