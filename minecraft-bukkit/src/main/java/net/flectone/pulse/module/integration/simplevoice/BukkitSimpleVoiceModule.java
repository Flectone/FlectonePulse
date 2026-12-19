package net.flectone.pulse.module.integration.simplevoice;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import net.flectone.pulse.file.FileFacade;
import org.bukkit.plugin.Plugin;

@Singleton
public class BukkitSimpleVoiceModule extends MinecraftSimpleVoiceModule {

    private final Plugin plugin;
    private final MinecraftSimpleVoiceIntegration simpleVoiceIntegration;

    private boolean registered;

    @Inject
    public BukkitSimpleVoiceModule(FileFacade fileFacade,
                                   Plugin plugin,
                                   MinecraftSimpleVoiceIntegration simpleVoiceIntegration) {
        super(fileFacade, simpleVoiceIntegration);

        this.plugin = plugin;
        this.simpleVoiceIntegration = simpleVoiceIntegration;
    }

    @Override
    public void onEnable() {
        try {
            if (!registered) {
                BukkitVoicechatService service = plugin.getServer().getServicesManager().load(BukkitVoicechatService.class);
                if (service == null) return;

                service.registerPlugin(simpleVoiceIntegration);
                registered = true;
            }

            super.onEnable();
        } catch (Exception e) {
            simpleVoiceIntegration.logHookFailed(e);
        }
    }

}
