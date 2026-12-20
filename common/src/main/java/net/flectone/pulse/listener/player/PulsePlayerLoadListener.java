package net.flectone.pulse.listener.player;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.annotation.Pulse;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.PlatformType;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.listener.PulseListener;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.Event;
import net.flectone.pulse.model.event.player.PlayerLoadEvent;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.platform.sender.ProxySender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.*;
import org.apache.commons.lang3.StringUtils;

import java.util.UUID;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class PulsePlayerLoadListener implements PulseListener {

    private final FileFacade fileFacade;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final PlatformServerAdapter platformServerAdapter;
    private final FPlayerService fPlayerService;
    private final ModerationService moderationService;
    private final PlaytimeService playtimeService;
    private final SocialService socialService;
    private final SkinService skinService;
    private final PlayerSwitchService playerSwitchService;
    private final ProxySender proxySender;
    private final ProxyRegistry proxyRegistry;
    private final TaskScheduler taskScheduler;

    @Pulse(priority = Event.Priority.LOW)
    public PlayerLoadEvent onPlayerLoadEvent(PlayerLoadEvent event) {
        FPlayer fPlayer = event.player();

        UUID currentPlayerUUID = fPlayer.uuid();
        String currentPlayerName = platformPlayerAdapter.getName(currentPlayerUUID);

        // player may have disconnected
        if (StringUtils.isBlank(currentPlayerName)) {
            return event.withCancelled(true);
        }

        String currentPlayerIp = platformPlayerAdapter.getIp(currentPlayerUUID);

        // clear any stale server-switch state from a previous switch away from this server
        playerSwitchService.setSwitching(currentPlayerUUID, false);

        // update moderations
        moderationService.invalidate(currentPlayerUUID);

        // check uuid and name
        boolean isNewPlayer = fPlayer.isUnknown();
        boolean mismatchedName = !fPlayer.name().equalsIgnoreCase(currentPlayerName);
        if (isNewPlayer || mismatchedName) {
            // invalidate real player uuid in cache
            fPlayerService.invalidate(currentPlayerUUID);
        }

        // insert or update player record in database
        fPlayer = fPlayerService.saveOrUpdate(currentPlayerUUID, currentPlayerName, currentPlayerIp, true);

        // maybe database closed and we need cancel this
        if (fPlayer.isUnknown()) {
            return event.withPlayer(fPlayer).withCancelled(true);
        }

        // save to cache
        fPlayer = fPlayerService.addCache(fPlayer);

        // update settings, colors, ignores cache
        socialService.invalidate(currentPlayerUUID);

        // update player skin
        skinService.invalidateProfileProperty(currentPlayerUUID);

        // minecraft locale will update via PacketEvents
        if (platformServerAdapter.getPlatformType() == PlatformType.HYTALE) {
            String currentPlayerLocale = platformPlayerAdapter.getLocale(currentPlayerUUID);
            socialService.updateLocale(fPlayer, currentPlayerLocale);
        }

        // update player server
        String currentServer = fileFacade.config().server();
        if (!currentServer.equals(socialService.getSetting(fPlayer, SettingText.SERVER))) {
            socialService.saveSetting(fPlayer, SettingText.SERVER, currentServer);
        }

        // player maybe in vanish but status is not saved. This is due to automatic vanish on login
        boolean hasVanishStatus = socialService.getSetting(fPlayer, SettingText.VANISH_STATUS) != null;
        if (!socialService.hasVanishIntegration()) {
            if (hasVanishStatus) {
                socialService.saveSetting(fPlayer, SettingText.VANISH_STATUS, null);
            }
        } else if (socialService.isVanished(fPlayer) && !hasVanishStatus) {
            socialService.saveSetting(fPlayer, SettingText.VANISH_STATUS, "1");
        }

        // update play time in database
        if (event.reload()) {
            playtimeService.updateLastSession(fPlayer);
        } else {
            playtimeService.updateJoinSession(fPlayer, isNewPlayer);
        }

        // confirm player connection
        if (proxyRegistry.hasEnabledProxy()) {
            FPlayer connectedPlayer = fPlayer;

            // this must be done after 2 tick so that minecraft has time to register a channel for the player,
            // otherwise message may not be sent to the proxy
            taskScheduler.runAsyncLater(() ->
                            // sender is used to pick connection to the proxy, so it must be joining player
                            proxySender.send(connectedPlayer, ModuleName.PLAYER_CONNECTED, _ -> {}, currentPlayerUUID),
                    5L
            );
        }

        return event.withPlayer(fPlayer);
    }

}
