package net.flectone.pulse.module.command.translateto;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Command;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.IntegrationMessageFormat;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.module.command.translateto.listener.TranslatetoProxyMessageListener;
import net.flectone.pulse.module.command.translateto.model.TranslatetoMessageContext;
import net.flectone.pulse.module.integration.IntegrationModule;
import net.flectone.pulse.module.message.format.translate.TranslateModule;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleCommandController;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.CommandParserProvider;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import net.flectone.pulse.util.WebUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.incendo.cloud.context.CommandContext;
import org.incendo.cloud.suggestion.BlockingSuggestionProvider;
import org.incendo.cloud.suggestion.Suggestion;
import org.jspecify.annotations.NonNull;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class TranslatetoModuleImpl implements TranslatetoModule {

    private final FileFacade fileFacade;
    private final CommandParserProvider commandParserProvider;
    private final IntegrationModule integrationModule;
    private final LazyInstance<TranslateModule> translateModule;
    private final MessageDispatcher messageDispatcher;
    private final MessagePipeline messagePipeline;
    private final ModuleController moduleController;
    private final ModuleCommandController commandModuleController;
    private final ListenerRegistry listenerRegistry;
    private final ProxyRegistry proxyRegistry;
    private final SocialService socialService;
    private final TaskScheduler taskScheduler;
    private final Gson gson;

    @Override
    public void onEnable() {
        String promptLanguage = commandModuleController.addPrompt(this, 0, Localization.Command.Prompt::language);
        String promptMessage = commandModuleController.addPrompt(this, 1, Localization.Command.Prompt::message);
        commandModuleController.registerCommand(this, manager -> manager
                .required(promptLanguage + " main", commandParserProvider.singleMessageParser(), languageSuggestion())
                .required(promptLanguage + " target", commandParserProvider.singleMessageParser(), languageSuggestion())
                .required(promptMessage, commandParserProvider.nativeMessageParser())
                .permission(permission().name())
        );

        if (proxyRegistry.hasEnabledProxy()) {
            listenerRegistry.register(TranslatetoProxyMessageListener.class);
        }
    }

    @Override
    public void onDisable() {
        commandModuleController.clearPrompts(this);
    }

    private @NonNull BlockingSuggestionProvider<FPlayer> languageSuggestion() {
        return (_, _) -> config().languages()
                .stream()
                .map(Suggestion::suggestion)
                .toList();
    }

    @Override
    public void execute(FPlayer fPlayer, CommandContext<FPlayer> commandContext) {
        if (moduleController.isDisabledFor(this, fPlayer, true)) return;

        String promptLanguage = commandModuleController.getPrompt(this, 0);
        String mainLang = commandContext.get(promptLanguage + " main");
        String targetLang = commandContext.get(promptLanguage + " target");

        String message = commandModuleController.getArgument(this, commandContext, 1);

        String messageToTranslate = translateModule.get().getMessage(message);
        if (StringUtils.isEmpty(messageToTranslate)) {
            messageToTranslate = message;
        }

        String finalMessageToTranslate = messageToTranslate;
        taskScheduler.runAsync(name(), () -> sendTranslation(fPlayer, message, mainLang, targetLang, finalMessageToTranslate));
    }

    private void sendTranslation(FPlayer fPlayer, String message, String mainLang, String targetLang, String messageToTranslate) {
        String translatedMessage = translate(fPlayer, mainLang, targetLang, messageToTranslate);
        if (translatedMessage.isEmpty()) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullOrError())
                            .build()
                    )
                    .build()
            );

            return;
        }

        messageDispatcher.dispatch(EventMetadata.builder()
                .range(config().range())
                .destination(config().destination())
                .sound(soundOrThrow())
                .messageContext(fResolver -> TranslatetoMessageContext.builder()
                        .base(MessageContext.builder()
                                .module(this.name())
                                .sender(fPlayer)
                                .receiver(fResolver)
                                .message(localization(fResolver).format())
                                .tagResolvers(
                                        messagePipeline.resolver("language", Tag.inserting(Component.text(targetLang))),
                                        messagePipeline.messageTag(fPlayer, fResolver, translatedMessage)
                                )
                                .build()
                        )
                        .string(translatedMessage)
                        .targetLanguage(targetLang)
                        .messageToTranslate(messageToTranslate)
                        .build()
                )
                .proxy(dataOutputStream -> {
                    dataOutputStream.writeUTF(targetLang);
                    dataOutputStream.writeUTF(translatedMessage);
                    dataOutputStream.writeUTF(messageToTranslate);
                })
                .integration(() -> IntegrationMessageFormat.builder()
                        .format(string -> Strings.CS.replace(string, "<language>", targetLang))
                        .messageNames(List.of(name().name() + "_" + targetLang.toUpperCase()))
                        .build()
                )
                .build()
        );
    }

    @Override
    public ModuleName name() {
        return ModuleName.COMMAND_TRANSLATETO;
    }

    @Override
    public Command.Translateto config() {
        return fileFacade.command().translateto();
    }

    @Override
    public Permission.Command.Translateto permission() {
        return fileFacade.permission().command().translateto();
    }

    @Override
    public Localization.Command.Translateto localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).command().translateto();
    }

    @Override
    public String replaceLanguage(FPlayer fPlayer, String targetLang) {
        return Strings.CS.replace(localization(fPlayer).format(), "<language>", targetLang);
    }

    @Override
    public String translate(FPlayer fPlayer, String source, String target, String text) {
        return switch (config().service()) {
            case DEEPL -> integrationModule.deeplTranslate(fPlayer, source, target, text);
            case GOOGLE -> googleTranslate(source, target, text);
            case YANDEX -> integrationModule.yandexTranslate(fPlayer, source, target, text);
        };
    }

    @Override
    public String googleTranslate(String source, String lang, String text) {
        HttpURLConnection connection = null;
        try {
            String encodedSource = URLEncoder.encode(source, StandardCharsets.UTF_8);
            String encodedLang = URLEncoder.encode(lang, StandardCharsets.UTF_8);
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8);
            URL url = new URI("https://translate.googleapis.com/translate_a/single?client=gtx&sl=" + encodedSource + "&tl="
                    + encodedLang + "&dt=t&q=" + encodedText + "&ie=UTF-8&oe=UTF-8").toURL();

            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setRequestProperty("User-Agent", WebUtil.USER_AGENT);

            StringBuilder response = new StringBuilder();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String inputLine;
                while ((inputLine = in.readLine()) != null) {
                    response.append(inputLine);
                }
            }

            JsonArray root = gson.fromJson(response.toString(), JsonArray.class);
            if (root == null || root.isEmpty() || !root.get(0).isJsonArray()) return "";

            StringBuilder translated = new StringBuilder();
            for (JsonElement segmentElement : root.get(0).getAsJsonArray()) {
                if (!segmentElement.isJsonArray()) continue;

                JsonArray segment = segmentElement.getAsJsonArray();
                if (segment.isEmpty() || segment.get(0).isJsonNull()) continue;

                translated.append(segment.get(0).getAsString());
            }

            return translated.toString();
        } catch (Exception _) {
            return "";
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}