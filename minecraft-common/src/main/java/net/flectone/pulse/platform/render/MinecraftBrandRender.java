package net.flectone.pulse.platform.render;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPluginMessage;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.sender.MinecraftPacketSender;
import net.flectone.pulse.serializer.BrandPacketSerializer;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.kyori.adventure.text.Component;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftBrandRender implements BrandRender {

    private static final String RESET_STYLE = "§r";
    private static final String LEGACY_BRAND_CHANNEL = "MC|Brand";

    private final MinecraftPacketSender packetSender;
    private final MinecraftPacketProvider packetProvider;
    private final BrandPacketSerializer brandPacketSerializer;
    private final ComponentSerializer componentSerializer;

    @Override
    public void render(FPlayer fPlayer, Component component) {
        String message = componentSerializer.toLegacy(component) + RESET_STYLE;
        String channel = packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_13)
                ? BrandPacketSerializer.MINECRAFT_BRAND
                : LEGACY_BRAND_CHANNEL;

        packetSender.send(fPlayer, new WrapperPlayServerPluginMessage(channel, brandPacketSerializer.serialize(message)));
    }

}
