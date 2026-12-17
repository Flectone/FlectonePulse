package net.flectone.pulse.listener.player;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.mojang.authlib.GameProfile;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.platform.adapter.NeoForgeVersionAdapter;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.serializer.NeoForgeComponentSerializer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;

import java.util.UUID;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class NeoForgePlayerLoginListener {

    private final FileFacade fileFacade;
    private final MinecraftPacketProvider packetProvider;
    private final PlayerPreLoginProcessor playerPreLoginProcessor;
    private final NeoForgeComponentSerializer componentSerializer;
    private final NeoForgeVersionAdapter neoForgeVersionAdapter;

    public void onPreLogin(RegisterConfigurationTasksEvent event) {
        if (fileFacade.config().internal().usePacketLoginListener() && packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_20_2)) return;
        if (!(event.getListener() instanceof ServerConfigurationPacketListenerImpl packetListener)) {
            return;
        }

        GameProfile profile = packetListener.getOwner();
        if (profile == null) return;

        UUID uuid = neoForgeVersionAdapter.getId(profile);
        String name = neoForgeVersionAdapter.getName(profile);

        playerPreLoginProcessor.processLogin(uuid, name, loginEvent -> {
            try {
                packetListener.disconnect(componentSerializer.toNeoForge(loginEvent.kickReason()));
            } catch (Throwable _) {
                packetListener.disconnect(Component.empty());
            }
        });
    }

}
