package net.flectone.pulse.listener.player;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserDisconnectEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.attribute.Attributes;
import com.github.retrooper.packetevents.protocol.chat.ChatTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerDisconnect;
import com.github.retrooper.packetevents.wrapper.login.server.WrapperLoginServerLoginSuccess;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientSettings;
import com.github.retrooper.packetevents.wrapper.play.server.*;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.FlectonePulseAPI;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.dispatcher.EventDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.MessageReceiveEvent;
import net.flectone.pulse.model.event.player.PlayerPersistAndDisposeEvent;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.render.HeadTextRender;
import net.flectone.pulse.platform.render.MinecraftHeadTextRender;
import net.flectone.pulse.platform.sender.MinecraftPacketSender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.apache.commons.lang3.tuple.Pair;

import java.util.Optional;
import java.util.UUID;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class MinecraftPacketPlayerConnectionListener implements PacketListener {

    private final FileFacade fileFacade;
    private final FPlayerService fPlayerService;
    private final SocialService socialService;
    private final EventDispatcher eventDispatcher;
    private final MinecraftPacketProvider packetProvider;
    private final MinecraftPacketSender packetSender;
    private final PlayerPreLoginProcessor playerPreLoginProcessor;
    private final TaskScheduler taskScheduler;
    private final HeadTextRender headTextRender;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final FLogger fLogger;

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        PacketTypeCommon packetType = event.getPacketType();

        UUID uuid = event.getUser().getUUID();
        if (uuid == null) return;

        if (packetType == PacketType.Play.Client.TELEPORT_CONFIRM) {
            headTextRender.updatePassengers(uuid);
            return;
        }

        if (packetType != PacketType.Play.Client.CLIENT_SETTINGS
                && packetType != PacketType.Configuration.Client.CLIENT_SETTINGS) return;

        FPlayer fPlayer = fPlayerService.getFPlayer(uuid);

        WrapperPlayClientSettings wrapperPlayClientSettings = new WrapperPlayClientSettings(event);
        String wrapperLocale = wrapperPlayClientSettings.getLocale();

        if (wrapperLocale.equals(socialService.getSetting(fPlayer, SettingText.LOCALE))) return;
        if (fPlayer.isOnline() && socialService.updateLocale(fPlayer, wrapperLocale)) return;

        // first time player joined, wait for it to be added
        taskScheduler.runAsyncLater(() -> socialService.updateLocale(fPlayerService.getFPlayer(uuid), wrapperLocale), 40L);
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;

        PacketTypeCommon packetType = event.getPacketType();
        switch (packetType) {
            case PacketType.Play.Server.SPAWN_PLAYER -> {
                WrapperPlayServerSpawnPlayer wrapperPlayServerSpawnPlayer = new WrapperPlayServerSpawnPlayer(event);
                UUID holderUUID = wrapperPlayServerSpawnPlayer.getUUID();
                UUID viewerUUID = event.getUser().getUUID();

                event.getTasksAfterSend().add(() -> headTextRender.remove(holderUUID, viewerUUID));
            }
            case PacketType.Play.Server.SPAWN_ENTITY -> {
                WrapperPlayServerSpawnEntity wrapperPlayServerSpawnEntity = new WrapperPlayServerSpawnEntity(event);
                if (wrapperPlayServerSpawnEntity.getEntityType() != EntityTypes.PLAYER) return;

                UUID viewerUUID = event.getUser().getUUID();
                wrapperPlayServerSpawnEntity.getUUID().ifPresent(holderUUID ->
                        event.getTasksAfterSend().add(() -> headTextRender.remove(holderUUID, viewerUUID))
                );
            }
            case PacketType.Play.Server.DEATH_COMBAT_EVENT -> {
                UUID playerUUID = event.getUser().getUUID();
                headTextRender.remove(playerUUID);
            }
            case PacketType.Play.Server.SET_PASSENGERS -> {
                WrapperPlayServerSetPassengers wrapper = new WrapperPlayServerSetPassengers(event);
                UUID playerUUID = platformPlayerAdapter.getPlayerByEntityId(wrapper.getEntityId());
                if (playerUUID == null) return;

                UUID viewerUUID = event.getUser().getUUID();
                if (viewerUUID == null) return;

                int[] passengers = wrapper.getPassengers();
                event.getTasksAfterSend().add(() -> {
                    if (headTextRender instanceof MinecraftHeadTextRender minecraftHeadTextRender) {
                        minecraftHeadTextRender.setPassengers(playerUUID, viewerUUID, passengers);
                    } else {
                        headTextRender.setPassengers(playerUUID, passengers);
                    }
                });
            }
            case PacketType.Play.Server.UPDATE_ATTRIBUTES -> {
                WrapperPlayServerUpdateAttributes wrapper = new WrapperPlayServerUpdateAttributes(event);
                UUID playerUUID = platformPlayerAdapter.getPlayerByEntityId(wrapper.getEntityId());
                if (playerUUID == null) return;

                wrapper.getProperties().stream()
                        .filter(property -> property.getAttribute() == Attributes.SCALE)
                        .findFirst()
                        .ifPresent(property -> headTextRender.setScale(playerUUID, (float) property.calcValue()));
            }
            case PacketType.Login.Server.LOGIN_SUCCESS -> handleLoginSuccess(event);
            default -> {
                Optional<Pair<Component, Boolean>> optionalPair = toMessageReceiveEvent(event);
                if (optionalPair.isEmpty()) return;

                User user = event.getUser();
                if (user == null) return;

                UUID userUUID = user.getUUID();
                if (userUUID == null) return;

                Pair<Component, Boolean> pair = optionalPair.get();

                // skip minecraft warning
                if (pair.getLeft() instanceof TranslatableComponent translatableComponent && translatableComponent.key().equals("multiplayer.message_not_delivered")) {
                    event.setCancelled(true);
                    return;
                }

                FPlayer fPlayer = fPlayerService.getFPlayer(userUUID);
                MessageReceiveEvent messageReceiveEvent = eventDispatcher.dispatch(new MessageReceiveEvent(fPlayer, pair.getLeft(), pair.getRight()));
                if (messageReceiveEvent.cancelled()) {
                    event.setCancelled(true);
                }
            }
        }
    }

    @Override
    public void onUserDisconnect(UserDisconnectEvent event) {
        UUID uuid = event.getUser().getUUID();
        if (uuid == null) {
            // this user must be processed by PlatformConnectionListener
            return;
        }

        if (FlectonePulseAPI.isDisabling()) {
            persistAndDisposePlayer(uuid);
        } else {
            taskScheduler.runAsyncLater(() -> persistAndDisposePlayer(uuid), 5L);
        }
    }

    private void persistAndDisposePlayer(UUID uuid) {
        if (!FlectonePulseAPI.isDisabling() && platformPlayerAdapter.isOnline(uuid)) return;

        FPlayer fPlayer = fPlayerService.getFPlayer(uuid);
        if (!fPlayer.isOnline()) return;

        eventDispatcher.dispatch(new PlayerPersistAndDisposeEvent(fPlayer));
    }

    private void handleLoginSuccess(PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Login.Server.LOGIN_SUCCESS) return;
        if (!fileFacade.config().internal().usePacketLoginListener()) return;

        // only for 1.20.2 and newer versions because there is a configuration stage and there are no problems
        if (!packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_20_2)) return;

        WrapperLoginServerLoginSuccess wrapper = new WrapperLoginServerLoginSuccess(event);
        UserProfile userProfile = wrapper.getUserProfile();

        UUID uuid = userProfile.getUUID();
        if (uuid == null) return;

        String playerName = userProfile.getName();
        if (playerName == null) return;

        playerPreLoginProcessor.processLogin(uuid, playerName, loginEvent -> {
            event.setCancelled(true);

            packetSender.send(uuid, new WrapperLoginServerDisconnect(loginEvent.kickReason()));
        });
    }

    private Optional<Pair<Component, Boolean>> toMessageReceiveEvent(PacketSendEvent event) {
        Component component = null;
        boolean overlay = false;

        try {
            if (event.getPacketType() == PacketType.Play.Server.CHAT_MESSAGE) {
                WrapperPlayServerChatMessage wrapper = new WrapperPlayServerChatMessage(event);
                component = wrapper.getMessage().getChatContent();
                overlay = wrapper.getMessage().getType() == ChatTypes.GAME_INFO;
            } else if (event.getPacketType() == PacketType.Play.Server.SYSTEM_CHAT_MESSAGE) {
                WrapperPlayServerSystemChatMessage wrapper = new WrapperPlayServerSystemChatMessage(event);
                component = wrapper.getMessage();
                overlay = wrapper.isOverlay();
            }
        } catch (Exception e) {
            fLogger.warning("Error when reading a PacketType.Play.Server.%s, THIS IS NOT A FLECTONEPULSE BUG, Report to PacketEvents: %s", event.getPacketType(), e.getMessage());
        }

        if (component != null) {
            return Optional.of(Pair.of(component, overlay));
        }

        return Optional.empty();
    }
}
