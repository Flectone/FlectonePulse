package net.flectone.pulse.module.message.vanilla.listener;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.Combat;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChangeGameState;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCombatEvent;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.module.message.vanilla.MinecraftVanillaModule;
import net.flectone.pulse.module.message.vanilla.extractor.MinecraftComponentExtractor;
import net.flectone.pulse.module.message.vanilla.model.ParsedComponent;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.service.FPlayerService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;

import java.util.Optional;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftPacketVanillaListener implements PacketListener {

    private static final TranslatableComponent NOT_VALID_MESSAGE = Component.translatable("block.minecraft.spawn.not_valid");
    private static final TranslatableComponent LEGACY_NOT_VALID_MESSAGE = Component.translatable("block.minecraft.bed.not_valid");

    private final FPlayerService fPlayerService;
    private final MinecraftVanillaModule vanillaModule;
    private final MinecraftComponentExtractor extractor;
    private final MinecraftPacketProvider packetProvider;

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.getPacketType() == PacketType.Play.Server.DEATH_COMBAT_EVENT && vanillaModule.config().cancelDefaultDeathScreen()) {
            event.setCancelled(true);
            return;
        }

        if (event.getPacketType() == PacketType.Play.Server.COMBAT_EVENT && vanillaModule.config().cancelDefaultDeathScreen()
                && new WrapperPlayServerCombatEvent(event).getCombat() == Combat.ENTITY_DEAD) {
            event.setCancelled(true);
            return;
        }

        if (event.getPacketType() != PacketType.Play.Server.CHANGE_GAME_STATE) return;

        WrapperPlayServerChangeGameState wrapper = new WrapperPlayServerChangeGameState(event);
        if (wrapper.getReason() != WrapperPlayServerChangeGameState.Reason.NO_RESPAWN_BLOCK_AVAILABLE) return;

        Optional<ParsedComponent> parsedComponent = extractor.extract(packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_16) ? NOT_VALID_MESSAGE : LEGACY_NOT_VALID_MESSAGE);
        if (parsedComponent.isEmpty()) return;

        event.setCancelled(true);

        vanillaModule.send(fPlayerService.getFPlayer(event.getUser().getUUID()), parsedComponent.get());
    }

}
