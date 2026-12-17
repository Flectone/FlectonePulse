package net.flectone.pulse.module.integration.yandex;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.integration.FIntegration;
import yandex.cloud.api.ai.translate.v2.TranslationServiceGrpc;
import yandex.cloud.api.ai.translate.v2.TranslationServiceOuterClass;
import yandex.cloud.sdk.ServiceFactory;
import yandex.cloud.sdk.auth.Auth;

import java.time.Duration;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class YandexIntegration implements FIntegration {

    private final FileFacade fileFacade;
    @Getter private final FLogger fLogger;

    private volatile ServiceFactory factory;

    public String translate(String source, String target, String text) {
        ServiceFactory currentFactory = factory;
        if (currentFactory == null) return text;

        try {
            TranslationServiceGrpc.TranslationServiceBlockingStub translationService = currentFactory.create(
                    TranslationServiceGrpc.TranslationServiceBlockingStub.class,
                    TranslationServiceGrpc::newBlockingStub
            );

            TranslationServiceOuterClass.TranslateRequest.Builder requestBuilder = TranslationServiceOuterClass.TranslateRequest.newBuilder()
                    .setTargetLanguageCode(target)
                    .setFormat(TranslationServiceOuterClass.TranslateRequest.Format.PLAIN_TEXT)
                    .addTexts(text)
                    .setFolderId(fileFacade.integration().yandex().folderId());

            if (source != null && !"auto".equalsIgnoreCase(source)) {
                requestBuilder.setSourceLanguageCode(source);
            }

            TranslationServiceOuterClass.TranslateResponse response = translationService.translate(requestBuilder.build());
            if (response.getTranslationsCount() == 0) return text;

            return response.getTranslations(0).getText();
        } catch (Exception e) {
            fLogger.warning(e);
            return text;
        }
    }

    @Override
    public String getIntegrationName() {
        return "Yandex";
    }

    @Override
    public void hook() {
        try {
            factory = ServiceFactory.builder()
                    .credentialProvider(Auth.oauthTokenBuilder().oauth(fileFacade.integration().yandex().token()))
                    .requestTimeout(Duration.ofMinutes(1))
                    .build();

            logHook();
        } catch (Exception e) {
            fLogger.warning(e);
        }
    }

    @Override
    public void unhook() {
        factory = null;
        logUnhook();
    }

}
