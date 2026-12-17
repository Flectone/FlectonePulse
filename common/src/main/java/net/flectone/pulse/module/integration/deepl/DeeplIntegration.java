package net.flectone.pulse.module.integration.deepl;

import com.deepl.api.DeepLClient;
import com.deepl.api.DeepLClientOptions;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.integration.FIntegration;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class DeeplIntegration implements FIntegration {

    private final FileFacade fileFacade;
    @Getter private final FLogger fLogger;

    private volatile DeepLClient client;

    public String translate(String source, String target, String text) {
        DeepLClient currentClient = client;
        if (currentClient == null) return text;

        try {
            return currentClient.translateText(text, "auto".equalsIgnoreCase(source) ? null : source, target).getText();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fLogger.warning(e);
            return text;
        } catch (Exception e) {
            fLogger.warning(e);
            return text;
        }
    }

    @Override
    public String getIntegrationName() {
        return "Deepl";
    }

    @Override
    public void hook() {
        try {
            client = new DeepLClient(fileFacade.integration().deepl().authKey(), new DeepLClientOptions());

            logHook();
        } catch (Exception e) {
            logHookFailed(e);
        }
    }

    @Override
    public void unhook() {
        client = null;
        logUnhook();
    }

}
