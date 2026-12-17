package net.flectone.pulse.listener.dialog;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientCustomClickAction;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.platform.controller.MinecraftDialogController;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftPacketDialogListener implements PacketListener {

    private static final int MAX_CLICKS = 5;

    private final @Named("dialogClick") Cache<UUID, AtomicInteger> dialogClickCache;
    private final MinecraftDialogController dialogController;

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (event.getPacketType() != PacketType.Play.Client.CUSTOM_CLICK_ACTION) return;

        User user = event.getUser();
        if (user == null || user.getUUID() == null) return;

        UUID uuid = user.getUUID();
        if (dialogController.get(uuid) == null) return;

        // close dialog for spam user
        if (isSpam(uuid)) return;

        WrapperPlayClientCustomClickAction wrapper = new WrapperPlayClientCustomClickAction(event);
        String key = wrapper.getId().getKey();

        dialogController.process(uuid, key, wrapper.getPayload());
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        User user = event.getUser();
        if (user == null || user.getUUID() == null) return;

        dialogController.close(user.getUUID());
    }

    public boolean isSpam(UUID uuid) {
        AtomicInteger count = dialogClickCache.get(uuid, _ -> new AtomicInteger());

        return count.incrementAndGet() > MAX_CLICKS;
    }

}
