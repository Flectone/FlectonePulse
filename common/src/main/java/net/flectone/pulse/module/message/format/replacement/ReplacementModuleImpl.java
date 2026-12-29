package net.flectone.pulse.module.message.format.replacement;

import com.github.benmanes.caffeine.cache.Cache;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.config.setting.PermissionSetting;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.converter.ImagePixelConverter;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.ComponentMessageContext;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.event.message.context.StringMessageContext;
import net.flectone.pulse.module.message.format.replacement.listener.PulseReplacementListener;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.formatter.UrlFormatter;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.flectone.pulse.service.SkinService;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class ReplacementModuleImpl implements ReplacementModule {

    private static final Pattern REPLACEMENT_TAG_PATTERN = Pattern.compile("(\\\\*)(<replacement)", Pattern.CASE_INSENSITIVE);

    private final Map<String, Pattern> triggerPatterns = new ConcurrentHashMap<>();

    private final @Named("replacementMessage") Cache<String, String> messageCache;
    private final @Named("replacementImage") Cache<String, Component> imageCache;
    private final FileFacade fileFacade;
    private final ListenerRegistry listenerRegistry;
    private final MessagePipeline messagePipeline;
    private final PlatformServerAdapter platformServerAdapter;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final SkinService skinService;
    private final SocialService socialService;
    private final UrlFormatter urlFormatter;
    private final PermissionChecker permissionChecker;
    private final ModuleController moduleController;
    private final ComponentSerializer componentSerializer;
    private final ImagePixelConverter imagePixelConverter;
    private final FLogger fLogger;

    @Override
    public void onEnable() {
        listenerRegistry.register(PulseReplacementListener.class);

        config().triggers().forEach((name, regex) -> {
            try {
                triggerPatterns.put(name, Pattern.compile(regex));
            } catch (Exception e) {
                fLogger.warning(e);
            }
        });
    }

    @Override
    public Set<PermissionSetting> permissions() {
        Set<PermissionSetting> permissions = new LinkedHashSet<>(ReplacementModule.super.permissions());
        permissions.addAll(permission().values().values());
        return Collections.unmodifiableSet(permissions);
    }

    @Override
    public void onDisable() {
        triggerPatterns.clear();
        messageCache.invalidateAll();
        imageCache.invalidateAll();
    }

    @Override
    public ModuleName name() {
        return ModuleName.MESSAGE_FORMAT_REPLACEMENT;
    }

    @Override
    public Message.Format.Replacement config() {
        return fileFacade.message().format().replacement();
    }

    @Override
    public Permission.Message.Format.Replacement permission() {
        return fileFacade.permission().message().format().replacement();
    }

    @Override
    public Localization.Message.Format.Replacement localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).message().format().replacement();
    }

    @Override
    public MessageContext format(MessageContext messageContext) {
        FEntity sender = messageContext.sender();
        if (moduleController.isDisabledFor(this, sender)) return messageContext;

        String contextMessage = messageContext.message();
        if (StringUtils.isEmpty(contextMessage)) return messageContext;

        String message = messageContext.isFlag(MessageFlag.PLAYER_MESSAGE)
                ? escapeReplacementTag(contextMessage)
                : contextMessage;

        if (sender.isUnknown()) {
            return messageContext.withMessage(processMessage(sender, message));
        }

        return messageContext.withMessage(messageCache.get(message, _ -> processMessage(sender, message)));
    }

    @Override
    public MessageContext addTags(MessageContext messageContext) {
        FEntity sender = messageContext.sender();
        if (moduleController.isDisabledFor(this, sender)) return messageContext;

        FPlayer receiver = messageContext.receiver();

        return messageContext.addTagResolver(messagePipeline.resolver(MessagePipeline.ReplacementTag.REPLACEMENT.getTagName(), (argumentQueue, _) -> {
            Tag.Argument argument = argumentQueue.peek();
            if (argument == null) return MessagePipeline.ReplacementTag.emptyTag();

            String name = argument.value();

            List<String> values = new ArrayList<>();
            while (argumentQueue.hasNext()) {
                Tag.Argument groupArg = argumentQueue.pop();
                values.add(groupArg.value());
            }

            String original = values.isEmpty() ? "" : values.removeLast();
            if (isUrl(name)) {
                original = urlFormatter.unescapeAmpersand(original);
            }

            if (!permissionChecker.check(sender, permission().values().get(name))) {
                return originalTag(original);
            }

            String replacement = localization(receiver).values().get(name);
            if (replacement == null) return originalTag(original);

            return switch (name) {
                case "ping" -> pingTag(messageContext, original);
                case "tps" -> tpsTag(messageContext);
                case "online" -> onlineTag(messageContext);
                case "coords" -> coordsTag(messageContext, original);
                case "stats" -> statsTag(messageContext, original);
                case "skin" -> skinTag(messageContext, original);
                case "item" -> itemTag(messageContext, original);
                case "url" -> {
                    if (values.size() < 2) {
                        yield original.isEmpty() ? originalTag(original) : urlTag(messageContext, original, original);
                    }

                    yield urlTag(messageContext, values.get(1), original);
                }
                case "image" -> {
                    if (values.size() < 2) {
                        yield original.isEmpty() ? originalTag(original) : imageTag(messageContext, original, original);
                    }

                    yield imageTag(messageContext, values.get(1), original);
                }
                case "spoiler" -> {
                    if (values.size() < 2) yield originalTag(original);

                    yield spoilerTag(messageContext, values.get(1));
                }
                default -> {
                    Pattern triggerPattern = triggerPatterns.get(name);
                    TagResolver[] resolvers = new TagResolver[Math.max(0, values.size() - 1)];

                    for (int i = 1; i < values.size(); i++) {
                        String groupValue = values.get(i);
                        boolean selfMatch = groupValue.equals(original) || (triggerPattern != null && triggerPattern.matcher(groupValue).find());

                        Component value = messagePipeline.build(MessageContext.builder()
                                .module(this.name())
                                .sender(sender)
                                .receiver(receiver)
                                .message(groupValue)
                                .flags(messageContext.flags())
                                .flags(
                                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                                        new boolean[]{true, !selfMatch && messageContext.isFlag(MessageFlag.REPLACEMENT_MODULE)}
                                )
                                .build()
                        );

                        resolvers[i - 1] = messagePipeline.resolver("message_" + i, value);
                    }

                    if (values.size() > 1 && replacement.contains("<raw_message_")) {
                        String[] searchList = new String[values.size() - 1];
                        String[] replacementList = new String[values.size() - 1];

                        for (int i = 1; i < values.size(); i++) {
                            searchList[i - 1] = "<raw_message_" + i + ">";
                            replacementList[i - 1] = values.get(i);
                        }

                        replacement = StringUtils.replaceEach(replacement, searchList, replacementList);
                    }

                    yield Tag.selfClosingInserting(messagePipeline.build(StringMessageContext.builder()
                            .base(MessageContext.builder()
                                    .module(this.name())
                                    .sender(sender)
                                    .receiver(receiver)
                                    .message(replacement)
                                    .flags(messageContext.flags())
                                    .flags(
                                            new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                                            new boolean[]{false, false}
                                    )
                                    .tagResolvers(resolvers)
                                    .build()
                            )
                            .string(original)
                            .build()
                    ));
                }
            };
        }));
    }

    private Tag originalTag(String original) {
        return Tag.selfClosingInserting(Component.text(original));
    }

    private String processMessage(FEntity sender, String message) {
        List<MatchInfo> matches = new ArrayList<>();

        triggerPatterns.forEach((name, pattern) -> {
            boolean isUrl = isUrl(name);
            Matcher matcher = pattern.matcher(message);

            while (matcher.find()) {
                // format only url/image for unknown senders
                if (sender.isUnknown() && !isUrl) continue;

                String replacement = buildReplacement(name, matcher, isUrl);
                matches.add(new MatchInfo(matcher.start(), matcher.end(), replacement));
            }
        });

        if (matches.isEmpty()) return message;

        matches.sort(Comparator.comparingInt(MatchInfo::start));

        StringBuilder stringBuilder = new StringBuilder();
        int lastPos = 0;
        for (MatchInfo matchInfo : matches) {
            if (matchInfo.start() < lastPos) continue;

            stringBuilder.append(message, lastPos, matchInfo.start());
            stringBuilder.append(matchInfo.replacement());
            lastPos = matchInfo.end();
        }

        stringBuilder.append(message.substring(lastPos));

        return stringBuilder.toString();
    }

    private String buildReplacement(String name, Matcher matcher, boolean isUrl) {
        StringBuilder stringBuilder = new StringBuilder("<replacement:\"").append(escapeTagArgument(name));
        for (int i = 1; i <= matcher.groupCount(); i++) {
            String groupText = matcher.group(i);
            if (groupText == null) {
                groupText = "";
            }

            stringBuilder
                    .append("\":\"")
                    .append(escapeTagArgument(
                            isUrl ? urlFormatter.escapeAmpersand(groupText) : groupText
                    ));
        }

        String original = matcher.group();
        stringBuilder
                .append("\":\"")
                .append(escapeTagArgument(
                        isUrl ? urlFormatter.escapeAmpersand(original) : original
                ));

        return stringBuilder.append("\">").toString();
    }

    private String escapeTagArgument(@Nullable String text) {
        if (text == null) return "";

        return StringUtils.replaceEach(text, new String[]{"\\", "\""}, new String[]{"\\\\", "\\\""});
    }

    private String escapeReplacementTag(String message) {
        Matcher matcher = REPLACEMENT_TAG_PATTERN.matcher(message);
        if (!matcher.find()) return message;

        StringBuilder result = new StringBuilder();
        do {
            String backslashes = matcher.group(1);
            String replacement = backslashes.length() % 2 == 0
                    ? backslashes + "\\" + matcher.group(2)
                    : matcher.group();
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        } while (matcher.find());
        matcher.appendTail(result);

        return result.toString();
    }

    private boolean isUrl(String name) {
        return name.equals("url") || name.equals("image");
    }

    private Tag spoilerTag(MessageContext messageContext, String spoilerText) {
        // skip deprecated issue <spoiler:\>
        if (spoilerText.equals("\\")) return MessagePipeline.ReplacementTag.emptyTag();

        Component parsedSpoiler = messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(messageContext.sender())
                .receiver(messageContext.receiver())
                .message(spoilerText)
                .flags(messageContext.flags())
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .build()
        );

        int length = Math.clamp(componentSerializer.toPlain(messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(messageContext.sender())
                .receiver(messageContext.receiver())
                .message(spoilerText)
                .flags(messageContext.flags())
                .flags(
                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.ITEM_DETECTION},
                        new boolean[]{true, false} // we don't need to double format "|| %item% ||"
                )
                .build()
        )).length(), 1, 256);

        Localization.Message.Format.Replacement replacement = localization(messageContext.receiver());
        String symbols = StringUtils.repeat(replacement.spoilerSymbol(), length);

        return Tag.selfClosingInserting(messagePipeline.build(StringMessageContext.builder()
                .base(MessageContext.builder()
                        .module(this.name())
                        .sender(messageContext.sender())
                        .receiver(messageContext.receiver())
                        .message(replacement.values().getOrDefault("spoiler", ""))
                        .flags(messageContext.flags())
                        .flag(MessageFlag.PLAYER_MESSAGE, false)
                        .tagResolvers(
                                messagePipeline.resolver("message_1", parsedSpoiler),
                                messagePipeline.resolver("symbols", Component.text(symbols))
                        )
                        .build()
                )
                .string(spoilerText)
                .build()
        ));
    }

    private Tag pingTag(MessageContext messageContext, String original) {
        if (!(messageContext.sender() instanceof FPlayer fPlayer)) return originalTag(original);

        return Tag.selfClosingInserting(messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(fPlayer)
                .receiver(messageContext.receiver())
                .message(Strings.CS.replace(
                        localization(messageContext.receiver()).values().getOrDefault("ping", ""),
                        "<value>",
                        String.valueOf(platformPlayerAdapter.getPing(fPlayer))
                ))
                .flags(messageContext.flags())
                .flags(
                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                        new boolean[]{false, false}
                )
                .build()
        ));
    }

    private Tag tpsTag(MessageContext messageContext) {
        return Tag.selfClosingInserting(messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(messageContext.sender())
                .receiver(messageContext.receiver())
                .message(Strings.CS.replace(
                        localization(messageContext.receiver()).values().getOrDefault("tps", ""),
                        "<value>",
                        platformServerAdapter.getTPS(messageContext.sender())
                ))
                .flags(messageContext.flags())
                .flags(
                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                        new boolean[]{false, false}
                )
                .build()
        ));
    }

    private Tag onlineTag(MessageContext messageContext) {
        return Tag.selfClosingInserting(messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(messageContext.sender())
                .receiver(messageContext.receiver())
                .message(Strings.CS.replace(
                        localization(messageContext.receiver()).values().getOrDefault("online", ""),
                        "<value>",
                        String.valueOf(platformServerAdapter.getOnlinePlayerCount())
                ))
                .flags(messageContext.flags())
                .flags(
                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                        new boolean[]{false, false}
                )
                .build()
        ));
    }

    private Tag coordsTag(MessageContext messageContext, String original) {
        PlatformPlayerAdapter.Coordinates coordinates = platformPlayerAdapter.getCoordinates(messageContext.sender());
        if (coordinates == null) return originalTag(original);

        return Tag.selfClosingInserting(messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(messageContext.sender())
                .receiver(messageContext.receiver())
                .message(StringUtils.replaceEach(
                        localization(messageContext.receiver()).values().getOrDefault("coords", ""),
                        new String[]{"<x>", "<y>", "<z>"},
                        new String[]{
                                String.valueOf(coordinates.x()),
                                String.valueOf(coordinates.y()),
                                String.valueOf(coordinates.z())
                        }
                ))
                .flags(messageContext.flags())
                .flags(
                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                        new boolean[]{false, false}
                )
                .build()
        ));
    }

    private Tag statsTag(MessageContext messageContext, String original) {
        PlatformPlayerAdapter.Statistics statistics = platformPlayerAdapter.getStatistics(messageContext.sender());
        if (statistics == null) return originalTag(original);

        return Tag.selfClosingInserting(messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(messageContext.sender())
                .receiver(messageContext.receiver())
                .message(StringUtils.replaceEach(
                        localization(messageContext.receiver()).values().getOrDefault("stats", ""),
                        new String[]{"<hp>", "<armor>", "<exp>", "<food>", "<attack>"},
                        new String[]{
                                String.valueOf(statistics.health()),
                                String.valueOf(statistics.armor()),
                                String.valueOf(statistics.level()),
                                String.valueOf(statistics.food()),
                                String.valueOf(statistics.damage())
                        }
                ))
                .flags(messageContext.flags())
                .flags(
                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                        new boolean[]{false, false}
                )
                .build()
        ));
    }

    private Tag skinTag(MessageContext messageContext, String original) {
        String url = skinService.getBodyUrl(messageContext.sender());
        if (StringUtils.isEmpty(url)) return originalTag(original);

        Component componentPixels = createImageComponent(url);

        return Tag.selfClosingInserting(messagePipeline.build(ComponentMessageContext.builder()
                .base(MessageContext.builder()
                        .module(this.name())
                        .sender(messageContext.sender())
                        .receiver(messageContext.receiver())
                        .message(Strings.CS.replace(
                                localization(messageContext.receiver()).values().getOrDefault("skin", ""),
                                "<message_1>",
                                url
                        ))
                        .flags(messageContext.flags())
                        .flags(
                                new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                                new boolean[]{false, false}
                        )
                        .tagResolver(messagePipeline.resolver("pixels", (_, _) -> Tag.inserting(componentPixels)))
                        .build()
                )
                .component(componentPixels)
                .build()
        ));
    }

    private Tag itemTag(MessageContext messageContext, String original) {
        Object itemStackObject = platformPlayerAdapter.getItem(messageContext.sender().uuid());
        if (itemStackObject == null) return originalTag(original);

        Component componentItem = platformServerAdapter.translateItemName(itemStackObject, messageContext.isFlag(MessageFlag.ITEM_DETECTION));

        return Tag.selfClosingInserting(messagePipeline.build(ComponentMessageContext.builder()
                .base(MessageContext.builder()
                        .module(this.name())
                        .sender(messageContext.sender())
                        .receiver(messageContext.receiver())
                        .message(localization(messageContext.receiver()).values().getOrDefault("item", ""))
                        .flags(messageContext.flags())
                        .flags(
                                new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE},
                                new boolean[]{false, false}
                        )
                        .tagResolver(messagePipeline.resolver("message_1", (_, _) -> Tag.selfClosingInserting(componentItem)))
                        .build()
                )
                .component(componentItem)
                .build()
        ));
    }

    private Tag urlTag(MessageContext messageContext, String url, String original) {
        url = urlFormatter.toASCII(urlFormatter.unescapeAmpersand(url));
        if (url.isEmpty()) return originalTag(original);
        if (messageContext.receiver().isUnknown() || messageContext.receiver().isConsole() || !messageContext.isFlag(MessageFlag.URL_PROCESSING)) return originalTag(original);

        String domain = urlFormatter.getDomainName(url);

        return Tag.selfClosingInserting(messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(messageContext.sender())
                .receiver(messageContext.receiver())
                .message(StringUtils.replaceEach(
                        localization(messageContext.receiver()).values().getOrDefault("url", ""),
                        new String[]{"<domain>", "<message_1>"},
                        new String[]{domain, url}
                ))
                .flags(messageContext.flags())
                .flags(
                        new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE, MessageFlag.LEGACY_COLOR_CONVERSION},
                        new boolean[]{false, false, false}
                )
                .build()
        ));
    }

    private Tag imageTag(MessageContext messageContext, String url, String original) {
        url = urlFormatter.toASCII(urlFormatter.unescapeAmpersand(url));
        if (url.isEmpty()) return originalTag(original);
        if (messageContext.receiver().isUnknown() || messageContext.receiver().isConsole() || !messageContext.isFlag(MessageFlag.URL_PROCESSING)) return originalTag(original);

        Pattern imagePattern = triggerPatterns.get("image");
        if (imagePattern != null && !imagePattern.matcher(url).find()) return originalTag(original);

        Component componentPixels = createImageComponent(url);

        String domain = urlFormatter.getDomainName(url);

        return Tag.selfClosingInserting(messagePipeline.build(ComponentMessageContext.builder()
                .base(MessageContext.builder()
                        .module(this.name())
                        .sender(messageContext.sender())
                        .receiver(messageContext.receiver())
                        .message(StringUtils.replaceEach(
                                localization(messageContext.receiver()).values().getOrDefault("image", ""),
                                new String[]{"<domain>", "<message_1>"},
                                new String[]{domain, url}
                        ))
                        .flags(messageContext.flags())
                        .flags(
                                new MessageFlag[]{MessageFlag.PLAYER_MESSAGE, MessageFlag.REPLACEMENT_MODULE, MessageFlag.LEGACY_COLOR_CONVERSION},
                                new boolean[]{false, false, false}
                        )
                        .tagResolver(messagePipeline.resolver("pixels", (_, _) -> Tag.inserting(componentPixels)))
                        .build()
                )
                .component(componentPixels)
                .build()
        ));
    }

    @Override
    public Component createImageComponent(String link) {
        return imageCache.get(link, _ -> {
            List<String> pixels = imagePixelConverter.convert(link);

            Component component = Component.empty();

            for (int i = 0; i < pixels.size(); i++) {
                component = component
                        .append(Component.newline())
                        .append(componentSerializer.fromStandard(pixels.get(i)));

                if (i == pixels.size() - 1) {
                    component = component
                            .append(Component.newline());
                }
            }

            return component;
        });
    }

    private record MatchInfo(
            int start,
            int end,
            String replacement
    ) {
    }

}