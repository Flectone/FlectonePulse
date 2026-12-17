package net.flectone.pulse.listener.inventory;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.model.inventory.MinecraftInventory;
import net.flectone.pulse.platform.controller.MinecraftInventoryController;

import java.util.UUID;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftPacketInventoryListener implements PacketListener {

    private final MinecraftInventoryController inventoryController;

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        User user = event.getUser();
        if (user == null || user.getUUID() == null) return;

        UUID uuid = user.getUUID();
        PacketTypeCommon packetType = event.getPacketType();

        if (packetType == PacketType.Play.Client.CLOSE_WINDOW) {
            inventoryController.close(uuid);
            return;
        }

        if (packetType == PacketType.Play.Client.CLICK_WINDOW) {
            MinecraftInventory inventory = inventoryController.get(uuid);
            if (inventory == null) return;

            event.setCancelled(true);

            inventoryController.process(uuid, new WrapperPlayClientClickWindow(event));
        }
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        User user = event.getUser();
        if (user == null || user.getUUID() == null) return;

        inventoryController.close(user.getUUID());
    }

}