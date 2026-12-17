package net.flectone.pulse.module.integration.triton;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.rexcantor64.triton.api.TritonAPI;
import com.rexcantor64.triton.api.events.PlayerChangeLanguageSpigotEvent;
import com.rexcantor64.triton.api.players.LanguagePlayer;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.integration.FIntegration;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class BukkitTritonIntegration implements Listener, FIntegration {

    private final FPlayerService fPlayerService;
    private final SocialService socialService;
    @Getter private final FLogger fLogger;

    @Override
    public String getIntegrationName() {
        return "Triton";
    }

    @EventHandler
    public void onPlayerChangeLanguageSpigotEvent(PlayerChangeLanguageSpigotEvent event) {
        if (event.isCancelled()) return;

        LanguagePlayer languagePlayer = event.getLanguagePlayer();
        if (languagePlayer == null || event.getNewLanguage() == null) return;

        FPlayer fPlayer = fPlayerService.getFPlayer(languagePlayer.getUUID());
        String newLanguage = event.getNewLanguage().getLanguageId();

        SettingText setting = SettingText.LOCALE;
        if (Objects.equals(socialService.getSetting(fPlayer, setting), newLanguage)) return;

        socialService.saveSetting(fPlayer, setting, newLanguage);
    }

    public @Nullable String getLocale(FPlayer fPlayer) {
        LanguagePlayer languagePlayer = TritonAPI.getInstance().getPlayerManager().get(fPlayer.uuid());
        return languagePlayer != null ? languagePlayer.getLanguageId() : null;
    }

}
