package net.flectone.pulse.pipeline;

import com.github.benmanes.caffeine.cache.Cache;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import net.flectone.minimessage.ZeroMiniMessage;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.dispatcher.EventDispatcher;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.translation.GlobalTranslator;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Singleton
public class HytaleMessagePipeline extends MessagePipelineImpl {

    private static final Map<String, Locale> LOCALE_CACHE = new ConcurrentHashMap<>();

    private final LazyInstance<SocialService> socialService;

    @Inject
    public HytaleMessagePipeline(FLogger fLogger,
                                 MiniMessage miniMessage,
                                 EventDispatcher eventDispatcher,
                                 ComponentSerializer componentSerializer,
                                 LazyInstance<SocialService> socialService,
                                 @Named("messageContext") Cache<MessageContext.CacheKey, Component> messageContextCache,
                                 @Named("legacyColorMessage") Cache<String, String> legacyColorMessageCache,
                                 Provider<Optional<ZeroMiniMessage>> zeroMiniMessageProvider,
                                 LazyInstance<PlatformPlayerAdapter> platformPlayerAdapter) {
        super(fLogger, miniMessage, eventDispatcher, componentSerializer, zeroMiniMessageProvider, platformPlayerAdapter, messageContextCache, legacyColorMessageCache);

        this.socialService = socialService;
    }

    @Override
    public @NonNull Component build(@Nullable EventMetadata eventMetadata, MessageContext messageContext) {
        Component component = super.build(eventMetadata, messageContext);
        if (Component.IS_NOT_EMPTY.test(component)) {
            return GlobalTranslator.render(component, getLocale(messageContext.receiver()));
        }

        return component;
    }

    public Locale getLocale(FPlayer fPlayer) {
        String locale = socialService.get().getSetting(fPlayer, SettingText.LOCALE);
        if (locale == null) return Locale.ENGLISH;

        return LOCALE_CACHE.computeIfAbsent(locale, string -> Locale.forLanguageTag(string.replace('_', '-')));
    }

}
