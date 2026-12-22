package net.flectone.pulse.pipeline;

import com.github.benmanes.caffeine.cache.Cache;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import net.flectone.minimessage.RenderOptions;
import net.flectone.minimessage.ZeroMiniMessage;
import net.flectone.minimessage.converter.LegacyColorConverter;
import net.flectone.minimessage.tag.CachingTagResolver;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.dispatcher.EventDispatcher;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.message.MessageFormattedEvent;
import net.flectone.pulse.model.event.message.MessageFormattingEvent;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.flectone.pulse.util.LazyInstance;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.Context;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.TagPattern;
import net.kyori.adventure.text.minimessage.tag.resolver.ArgumentQueue;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

@Singleton
public class MessagePipelineImpl implements MessagePipeline {

    private static final Key CLICK_KEY = Key.key("flectonepulse", "command");
    private static final Function<String, ClickEvent<?>> CUSTOM_CLICK_HANDLER = command -> ClickEvent.custom(
            CLICK_KEY,
            BinaryTagHolder.binaryTagHolder("{command:\"" + command.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}")
    );
    private static final Predicate<String> REMOVE_MISSING_TAGS = ReplacementTag::contains;

    private static final RenderOptions DEFAULT_OPTIONS = createRenderOptions(false, false, false);
    private static final RenderOptions REMOVE_DISABLED_OPTIONS = createRenderOptions(false, true, false);
    private static final RenderOptions CUSTOM_CLICK_OPTIONS = createRenderOptions(true, false, false);
    private static final RenderOptions CUSTOM_CLICK_REMOVE_DISABLED_OPTIONS = createRenderOptions(true, true, false);
    private static final RenderOptions PRESERVE_OPEN_OPTIONS = createRenderOptions(false, false, true);
    private static final RenderOptions PRESERVE_OPEN_REMOVE_DISABLED_OPTIONS = createRenderOptions(false, true, true);
    private static final RenderOptions PRESERVE_OPEN_CUSTOM_CLICK_OPTIONS = createRenderOptions(true, false, true);
    private static final RenderOptions PRESERVE_OPEN_CUSTOM_CLICK_REMOVE_DISABLED_OPTIONS = createRenderOptions(true, true, true);

    private final FLogger fLogger;
    private final MiniMessage miniMessage;
    private final EventDispatcher eventDispatcher;
    private final ComponentSerializer componentSerializer;
    private final Provider<Optional<ZeroMiniMessage>> zeroMiniMessageProvider;
    private final AtomicReference<@Nullable ZeroMiniMessage> zeroMiniMessage;
    private final LazyInstance<PlatformPlayerAdapter> platformPlayerAdapter;
    private final @Named("messageContext") Cache<MessageContext.CacheKey, Component> messageContextCache;
    private final @Named("legacyColorMessage") Cache<String, String> legacyColorMessageCache;

    @Inject
    public MessagePipelineImpl(FLogger fLogger,
                               MiniMessage miniMessage,
                               EventDispatcher eventDispatcher,
                               ComponentSerializer componentSerializer,
                               Provider<Optional<ZeroMiniMessage>> zeroMiniMessageProvider,
                               LazyInstance<PlatformPlayerAdapter> platformPlayerAdapter,
                               @Named("messageContext") Cache<MessageContext.CacheKey, Component> messageContextCache,
                               @Named("legacyColorMessage") Cache<String, String> legacyColorMessageCache) {
        this.fLogger = fLogger;
        this.miniMessage = miniMessage;
        this.eventDispatcher = eventDispatcher;
        this.componentSerializer = componentSerializer;
        this.zeroMiniMessageProvider = zeroMiniMessageProvider;
        this.zeroMiniMessage = new AtomicReference<>(zeroMiniMessageProvider.get().orElse(null));
        this.platformPlayerAdapter = platformPlayerAdapter;
        this.messageContextCache = messageContextCache;
        this.legacyColorMessageCache = legacyColorMessageCache;
    }

    public @Nullable ZeroMiniMessage getZeroMiniMessage() {
        return zeroMiniMessage.get();
    }

    public void reload() {
        ZeroMiniMessage previous = zeroMiniMessage.getAndSet(zeroMiniMessageProvider.get().orElse(null));
        if (previous != null) {
            previous.close();
        }
    }

    public void close() {
        ZeroMiniMessage current = zeroMiniMessage.get();
        if (current != null) {
            current.close();
        }
    }

    private static RenderOptions createRenderOptions(boolean customClick, boolean removeDisabledTags, boolean preserveOpenColorTags) {
        return RenderOptions.builder()
                .ignoreStraySelfClosingTags(removeDisabledTags)
                .preserveOpenColorTags(preserveOpenColorTags)
                .runCommandClickHandler(customClick ? CUSTOM_CLICK_HANDLER : null)
                .removeMissingTags(removeDisabledTags ? REMOVE_MISSING_TAGS : null)
                .build();
    }

    private static RenderOptions resolveRenderOptions(boolean customClick, boolean removeDisabledTags, boolean preserveOpenColorTags) {
        if (preserveOpenColorTags) {
            if (customClick) {
                return removeDisabledTags ? PRESERVE_OPEN_CUSTOM_CLICK_REMOVE_DISABLED_OPTIONS : PRESERVE_OPEN_CUSTOM_CLICK_OPTIONS;
            }

            return removeDisabledTags ? PRESERVE_OPEN_REMOVE_DISABLED_OPTIONS : PRESERVE_OPEN_OPTIONS;
        }

        if (customClick) {
            return removeDisabledTags ? CUSTOM_CLICK_REMOVE_DISABLED_OPTIONS : CUSTOM_CLICK_OPTIONS;
        }

        return removeDisabledTags ? REMOVE_DISABLED_OPTIONS : DEFAULT_OPTIONS;
    }

    @NonNull
    @Override
    public String buildStandard(MessageContext messageContext) {
        // add a space so that MiniMessage correctly deserializes closed tags
        // https://github.com/Flectone/FlectonePulse/issues/243
        messageContext = messageContext.withMessage(messageContext.message() + " ");

        // build and serialize component
        String serializedComponent = componentSerializer.toStandard(build(null, messageContext, true));

        // remove last space
        return Strings.CS.removeEnd(serializedComponent, " ");
    }

    @NonNull
    @Override
    public String buildPlain(MessageContext messageContext) {
        return componentSerializer.toPlain(build(messageContext));
    }

    @NonNull
    @Override
    public String buildLegacy(MessageContext messageContext) {
        return componentSerializer.toLegacy(build(messageContext));
    }

    @Override
    public Optional<String> buildLegacy(@NonNull FPlayer fPlayer, @NonNull String message) {
        try {
            Component deserialized = componentSerializer.fromLegacy(message);

            MessageContext messageContext = MessageContext.builder()
                    .module(ModuleName.MESSAGE_FORMAT)
                    .sender(fPlayer)
                    .message(Strings.CS.replace(message, "§", "&"))
                    .flags(
                            new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.OBJECT_DEFAULT_VALUE, MessageFlag.SPAM_MODULE},
                            new boolean[]{true, true, false}
                    )
                    .build();

            Component component = build(messageContext)
                    .applyFallbackStyle(deserialized.style())
                    .mergeStyle(deserialized);

            String formattedMessage = componentSerializer.toLegacy(component);
            if (!message.equalsIgnoreCase(formattedMessage)) {
                return Optional.of(formattedMessage);
            }

        } catch (Exception _) {
            // ignore problem
        }

        return Optional.empty();
    }

    @NonNull
    @Override
    public String buildJson(MessageContext messageContext) {
        return componentSerializer.toJson(build(messageContext));
    }

    @NonNull
    @Override
    public Component build(@Nullable EventMetadata eventMetadata, MessageContext messageContext) {
        return build(eventMetadata, messageContext, false);
    }

    private @NonNull Component build(@Nullable EventMetadata eventMetadata, MessageContext messageContext, boolean preserveOpenColorTags) {
        // no need to build empty message
        if (StringUtils.isEmpty(messageContext.message())) return Component.empty();

        // if a message is created very often, it can be retrieved from the cache
        // because it is only 1 second and context of placeholders will be correct
        MessageContext.CacheKey messageContextCacheKey = preserveOpenColorTags ? null : messageContext.createCacheKey();
        if (messageContextCacheKey != null) {
            Optional<Component> cachedComponent = getCachedComponent(eventMetadata, messageContext, messageContextCacheKey);
            if (cachedComponent.isPresent()) return cachedComponent.get();
        }

        MessageContext formattingContext = FormattingContext.wrap(messageContext);
        MessageFormattingEvent messageFormattingEvent = eventDispatcher.dispatch(new MessageFormattingEvent(eventMetadata, formattingContext));
        if (messageFormattingEvent.cancelled()) return Component.empty();

        MessageContext formattedContext = messageFormattingEvent.context();

        Component component = deserialize(formattedContext, preserveOpenColorTags);

        if (messageContextCacheKey != null && formattedContext.isFlag(MessageFlag.USE_CACHE)) {
            messageContextCache.put(messageContextCacheKey, component);
        }

        MessageFormattedEvent messageFormattedEvent = eventDispatcher.dispatch(
                new MessageFormattedEvent(eventMetadata, FormattingContext.unwrap(formattedContext), component)
        );
        if (messageFormattedEvent.cancelled()) return Component.empty();

        return messageFormattedEvent.component();
    }

    private Optional<Component> getCachedComponent(@Nullable EventMetadata eventMetadata, MessageContext messageContext, MessageContext.CacheKey messageContextCacheKey) {
        Component cachedComponent = messageContextCache.getIfPresent(messageContextCacheKey);
        if (cachedComponent == null) return Optional.empty();

        MessageFormattedEvent messageFormattedEvent = eventDispatcher.dispatch(new MessageFormattedEvent(eventMetadata, messageContext, cachedComponent));
        if (messageFormattedEvent.cancelled()) return Optional.of(Component.empty());

        return Optional.of(messageFormattedEvent.component());
    }

    @Override
    public @NonNull String parse(MessageContext messageContext) {
        String message = messageContext.message();
        if (StringUtils.isEmpty(message)) return "";

        return eventDispatcher.dispatch(new MessageFormattingEvent(FormattingContext.wrap(messageContext))).context().message();
    }

    @Override
    public @NonNull String convertLegacy(@Nullable String message) {
        if (StringUtils.isEmpty(message)) return "";
        if (message.indexOf('&') < 0 && message.indexOf('§') < 0 && message.indexOf('#') < 0) return message;

        ZeroMiniMessage engine = zeroMiniMessage.get();
        return legacyColorMessageCache.get(
                message,
                engine != null ? engine::convertLegacy : LegacyColorConverter::toMiniMessage
        );
    }

    @NonNull
    private Component deserialize(MessageContext messageContext, boolean preserveOpenColorTags) {
        boolean removeDisabledTags = messageContext.isFlag(MessageFlag.REMOVE_DISABLED_TAGS) && !messageContext.isFlag(MessageFlag.PLAYER_MESSAGE);
        boolean customClick = platformPlayerAdapter.get().supportsCustomClick(messageContext.receiver().uuid());
        ZeroMiniMessage engine = zeroMiniMessage.get();

        try {
            if (engine != null) {
                RenderOptions options = resolveRenderOptions(customClick, removeDisabledTags, preserveOpenColorTags);
                return engine.deserialize(messageContext.message(), messageContext.tagResolver(), options);
            }

            return deserializeDefault(messageContext, customClick, removeDisabledTags);
        } catch (Exception e) {
            fLogger.warning(e);
        }

        return Component.empty();
    }

    private Component deserializeDefault(MessageContext messageContext, boolean customClick, boolean removeDisabledTags) {
        TagResolver resolver = messageContext.tagResolver();
        if (removeDisabledTags) {
            resolver = TagResolver.resolver(resolver, ReplacementTag.emptyResolver(resolver));
        }

        if (customClick && resolver.has("click")) {
            TagResolver delegate = resolver;
            TagResolver clickOverride = TagResolver.resolver("click", (arguments, ctx) -> {
                if (arguments.hasNext()) {
                    String action = arguments.pop().lowerValue();
                    if ("run_command".equals(action) && arguments.hasNext()) {
                        return Tag.styling(CUSTOM_CLICK_HANDLER.apply(arguments.pop().value()));
                    }

                    arguments.reset();
                }

                return delegate.resolve("click", arguments, ctx);
            });
            resolver = TagResolver.resolver(delegate, clickOverride);
        }

        // always need to replace legacy § with & to avoid MiniMessage problems
        return miniMessage.deserialize(Strings.CS.replace(messageContext.message(), "§", "&"), resolver);
    }

    @Override
    public TagResolver messageTag(Component message) {
        return resolver("message", (_, _) -> Tag.inserting(message));
    }

    @Override
    public TagResolver messageTag(FEntity sender, FPlayer receiver, String message) {
        return messageTag(messageComponent(sender, receiver, message));
    }

    @Override
    public Component messageComponent(FEntity sender, FPlayer receiver, String message) {
        return build(MessageContext.builder()
                .module(ModuleName.MESSAGE_FORMAT)
                .sender(sender)
                .receiver(receiver)
                .message(message)
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .build()
        );
    }

    @Override
    public TagResolver targetTag(@TagPattern String tag, String formatTarget, FPlayer receiver, @Nullable FEntity target) {
        if (target == null) return ReplacementTag.emptyResolver(tag);

        return resolver(tag, (argumentQueue, _) -> {
            int targetIndex = 0;
            if (argumentQueue.hasNext()) {
                targetIndex = argumentQueue.pop().asInt().orElse(0);
            }

            MessageContext messageContext = MessageContext.builder()
                    .module(ModuleName.MESSAGE_FORMAT_NAMES)
                    .sender(target)
                    .receiver(receiver)
                    .message(Strings.CS.replace(formatTarget, "<index>", String.valueOf(targetIndex)))
                    .build();

            return Tag.selfClosingInserting(build(messageContext));
        });
    }

    @Override
    public TagResolver targetTag(@TagPattern String tag, FPlayer receiver, @Nullable FEntity target) {
        return targetTag(tag, "<display_name:<index>>", receiver, target);
    }

    @Override
    public TagResolver targetTag(FPlayer receiver, @Nullable FEntity target) {
        return targetTag("target", receiver, target);
    }

    @Override
    public @NonNull TagResolver resolver(@TagPattern @NonNull String name, @NonNull BiFunction<ArgumentQueue, Context, Tag> handler) {
        return new CachingTagResolver(name, handler, fLogger::warning);
    }

    @Override
    public @NonNull TagResolver resolver(@TagPattern @NonNull String name, @NonNull Tag tag) {
        return resolver(name, (_, _) -> tag);
    }

    @Override
    public @NonNull TagResolver resolver(@TagPattern @NonNull String name, @NonNull Component component) {
        return resolver(name, (_, _) -> Tag.selfClosingInserting(component));
    }

    @Override
    public @NonNull TagResolver resolver(@NonNull Set<String> names, @NonNull Tag tag) {
        return resolver(names, (_, _) -> tag);
    }

    @Override
    public @NonNull TagResolver resolver(@NonNull Set<String> names, @NonNull Component component) {
        return resolver(names, (_, _) -> Tag.selfClosingInserting(component));
    }

    @Override
    public @NonNull TagResolver resolver(@NonNull Set<String> names, @NonNull BiFunction<ArgumentQueue, Context, Tag> handler) {
        return new CachingTagResolver(names, handler, fLogger::warning);
    }

}
