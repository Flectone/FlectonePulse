package net.flectone.pulse.module.message.vanilla;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.player.Combat;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCombatEvent;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDeathCombatEvent;
import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.IntegrationMessageFormat;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.value.Range;
import net.flectone.pulse.module.message.vanilla.extractor.MinecraftComponentExtractor;
import net.flectone.pulse.module.message.vanilla.listener.MinecraftPacketVanillaListener;
import net.flectone.pulse.module.message.vanilla.listener.MinecraftPulseVanillaListener;
import net.flectone.pulse.module.message.vanilla.model.ParsedComponent;
import net.flectone.pulse.module.message.vanilla.model.VanillaMessageContext;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.provider.MinecraftPacketProvider;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.platform.sender.MinecraftPacketSender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.TranslationArgument;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.OptionalInt;
import java.util.Set;

@Singleton
public class MinecraftVanillaModule extends VanillaModuleImpl {

    private final MinecraftComponentExtractor extractor;
    private final ListenerRegistry listenerRegistry;
    private final MessagePipeline messagePipeline;
    private final MessageDispatcher messageDispatcher;
    private final PlatformPlayerAdapter platformPlayerAdapter;
    private final TaskScheduler taskScheduler;
    private final MinecraftPacketSender packetSender;
    private final ModuleController moduleController;
    private final SocialService socialService;
    private final Gson gson;
    private final MinecraftPacketProvider packetProvider;

    @Inject
    public MinecraftVanillaModule(FileFacade fileFacade,
                                  ProxyRegistry proxyRegistry,
                                  MinecraftComponentExtractor extractor,
                                  ListenerRegistry listenerRegistry,
                                  MessagePipeline messagePipeline,
                                  MessageDispatcher messageDispatcher,
                                  PlatformPlayerAdapter platformPlayerAdapter,
                                  TaskScheduler taskScheduler,
                                  MinecraftPacketSender packetSender,
                                  ModuleController moduleController,
                                  SocialService socialService,
                                  Gson gson,
                                  MinecraftPacketProvider packetProvider) {
        super(fileFacade, proxyRegistry, listenerRegistry, socialService);

        this.extractor = extractor;
        this.listenerRegistry = listenerRegistry;
        this.messagePipeline = messagePipeline;
        this.messageDispatcher = messageDispatcher;
        this.platformPlayerAdapter = platformPlayerAdapter;
        this.taskScheduler = taskScheduler;
        this.packetSender = packetSender;
        this.moduleController = moduleController;
        this.socialService = socialService;
        this.gson = gson;
        this.packetProvider = packetProvider;
    }

    @Override
    public void onEnable() {
        super.onEnable();

        extractor.reload();

        listenerRegistry.register(MinecraftPacketVanillaListener.class);
        listenerRegistry.register(MinecraftPulseVanillaListener.class);
    }

    public void send(FPlayer fPlayer, ParsedComponent parsedComponent) {
        taskScheduler.runAsync(() -> privateSend(fPlayer, parsedComponent));
    }

    private void privateSend(FPlayer fPlayer, ParsedComponent parsedComponent) {
        if (moduleController.isDisabledFor(this, fPlayer)) return;

        String vanillaMessageName = parsedComponent.vanillaMessage().name();
        boolean vanished = socialService.isVanished(fPlayer);

        EventMetadata.Builder eventMetadataBuilder = EventMetadata.builder()
                .range(parsedComponent.vanillaMessage().range())
                .filter(fResolver -> vanillaMessageName.isEmpty() || socialService.isSetting(fResolver, vanillaMessageName))
                .filter(fResolver -> socialService.canSeeVanished(fPlayer, fResolver, vanished))
                .destination(parsedComponent.vanillaMessage().destination())
                .messageContext(fResolver -> VanillaMessageContext.builder()
                        .base(MessageContext.builder()
                                .module(this.name())
                                .sender(fPlayer)
                                .receiver(fResolver)
                                .message(StringUtils.defaultString(localization(fResolver).types().get(parsedComponent.translationKey())))
                                .tagResolvers(argumentTag(fResolver, parsedComponent))
                                .build()
                        )
                        .parsedComponent(parsedComponent)
                        .fakeMessage(false)
                        .vanished(vanished)
                        .build()
                )
                .integration(() -> IntegrationMessageFormat.builder()
                        .messageNames(StringUtils.isNotEmpty(vanillaMessageName)
                                ? List.of(vanillaMessageName.toUpperCase(), parsedComponent.translationKey())
                                : List.of(parsedComponent.translationKey())
                        )
                        .build()
                )
                .proxy(dataOutputStream -> {
                    dataOutputStream.writeUTF(parsedComponent.translationKey());
                    dataOutputStream.writeUTF(gson.toJson(parsedComponent.arguments()));
                    dataOutputStream.writeBoolean(vanished);
                });

        if (parsedComponent.translationKey().startsWith("death.")) {
            FEntity target = getDeathTarget(parsedComponent);
            if (target instanceof FPlayer) {
                if (!target.equals(fPlayer)) {
                    if (parsedComponent.vanillaMessage().multiMessage()) return;
                } else {
                    sendPersonalDeath(fPlayer, messagePipeline.build(VanillaMessageContext.builder()
                            .base(MessageContext.builder()
                                    .module(this.name())
                                    .sender(fPlayer)
                                    .message(StringUtils.defaultString(localization(fPlayer).types().get(parsedComponent.translationKey())))
                                    .tagResolver(argumentTag(fPlayer, parsedComponent))
                                    .build()
                            )
                            .parsedComponent(parsedComponent)
                            .build()
                    ));
                }
            } else {
                eventMetadataBuilder
                        .range(Range.get(Range.Type.PLAYER))
                        .integration(() -> IntegrationMessageFormat.builder()
                                .messageNames(StringUtils.isNotEmpty(vanillaMessageName)
                                        ? List.of(vanillaMessageName.toUpperCase() + "_PET", parsedComponent.translationKey() + ".pet")
                                        : List.of(parsedComponent.translationKey() + ".pet")
                                )
                                .build()
                        );
            }
        } else if (parsedComponent.vanillaMessage().multiMessage()) {
            FEntity target = getDeathTarget(parsedComponent);
            if (target != null && !fPlayer.equals(target)) return;
        }

        messageDispatcher.dispatch(eventMetadataBuilder.build());
    }

    private FEntity getDeathTarget(ParsedComponent parsedComponent) {
        Object target = parsedComponent.arguments().get(0);
        return switch (target) {
            case FEntity fEntity -> fEntity;
            case Set<?> entities when entities.iterator().next() instanceof FEntity fEntity -> fEntity;
            default -> null;
        };
    }

    @Override
    public TagResolver argumentTag(FPlayer fResolver, ParsedComponent parsedComponent) {
        return messagePipeline.resolver(ARGUMENT, (argumentQueue, _) -> {
            if (!argumentQueue.hasNext()) return MessagePipeline.ReplacementTag.emptyTag();

            OptionalInt numberArgument = argumentQueue.pop().asInt();
            if (numberArgument.isEmpty()) return MessagePipeline.ReplacementTag.emptyTag();

            int number = numberArgument.getAsInt();
            if (number > parsedComponent.arguments().size()) return MessagePipeline.ReplacementTag.emptyTag();

            Object replacement = parsedComponent.arguments().get(number);
            if (replacement == null) return MessagePipeline.ReplacementTag.emptyTag();

            // <argument:...>
            if (!argumentQueue.hasNext()) return argumentResolver(fResolver, replacement);

            // <argument:...:...>
            if (!(replacement instanceof Component component)) return MessagePipeline.ReplacementTag.emptyTag();

            String type = argumentQueue.pop().lowerValue();
            return switch (type) {
                // <argument:...:text>
                case "text" -> Tag.selfClosingInserting(clearComponent(component));
                // <argument:...:text_without_chat_square_brackets>
                case "inner_text" -> Tag.selfClosingInserting(extractInnerText(component));
                // <argument:...:style>
                case "style" -> Tag.styling(style -> style.merge(component.style()));
                // <argument:...:hover_text:...>, <argument:...:hover_style>
                case "hover_text", "hover_style" -> {
                    HoverEvent<?> hoverEvent = findFirstHoverEvent(component);
                    if (hoverEvent == null) yield MessagePipeline.ReplacementTag.emptyTag();

                    // <argument:...:hover_style>
                    if (type.equals("hover_style")) yield Tag.styling(style -> style.hoverEvent(hoverEvent));

                    // <argument:...:hover_text:...>
                    yield Tag.selfClosingInserting(switch (hoverEvent.value()) {
                        case Component hoverComponent -> {
                            // <argument:...:hover_text>
                            if (!argumentQueue.hasNext()) yield clearComponent(hoverComponent);

                            OptionalInt childrenIndex = argumentQueue.pop().asInt();
                            if (childrenIndex.isEmpty()) yield Component.empty();

                            // <argument:...:hover_text:...>
                            yield extractHoverText(hoverComponent, childrenIndex.getAsInt());
                        }
                        case HoverEvent.ShowEntity showEntity -> showEntity.name() == null ? Component.empty() : showEntity.name();
                        case HoverEvent.ShowItem showItem -> Component.text(showItem.item().value());
                        default -> Component.empty();
                    });
                }
                default -> MessagePipeline.ReplacementTag.emptyTag();
            };
        });
    }

    private Tag argumentResolver(FPlayer fResolver, Object replacement) {
        return switch (replacement) {
            case FEntity fTarget -> Tag.selfClosingInserting(buildFEntityComponent(fTarget, fResolver));
            case Set<?> entities -> {
                Component component = Component.empty();

                boolean first = true;
                for (Object entity : entities) {
                    if (entity instanceof FEntity fTarget) {
                        component = component
                                .append(first ? Component.empty() : Component.text(", "))
                                .append(buildFEntityComponent(fTarget, fResolver));

                        first = false;
                    }
                }

                yield Tag.selfClosingInserting(component);
            }
            case Component component -> {
                TextColor color = component.color();
                if (NamedTextColor.GRAY.equals(component.color())
                        || NamedTextColor.WHITE.equals(component.color())
                        || NamedTextColor.AQUA.equals(component.color())) {
                    color = null;
                }

                // fix serialization issue [%s] for console and integration
                if ((fResolver.isUnknown() || fResolver.isConsole()) && component instanceof TranslatableComponent translatableComponent
                        && translatableComponent.key().equals("chat.square_brackets")) {
                    yield Tag.selfClosingInserting(
                            Component.text("[").color(color)
                                    .append(extractor.getValueComponent(component))
                                    .append(Component.text("]"))
                    );
                }

                yield Tag.selfClosingInserting(component.color(color));
            }
            default -> MessagePipeline.ReplacementTag.emptyTag();
        };
    }

    private Component buildFEntityComponent(FEntity fTarget, FPlayer fResolver) {
        Localization.Message.Vanilla localization = localization(fResolver);
        return messagePipeline.build(MessageContext.builder()
                .module(this.name())
                .sender(fTarget)
                .receiver(fResolver)
                .message(fTarget.type().equals(FPlayer.PLAYER_TYPE)
                        ? localization.formatPlayer()
                        : localization.formatEntity()
                )
                .build()
        );
    }

    private Component extractInnerText(Component component) {
        if (!(component instanceof TranslatableComponent translatableComponent)) return Component.empty();
        if (!translatableComponent.key().equals("chat.square_brackets")) return Component.empty();

        return clearComponent(extractor.getValueComponent(component));
    }

    private Component extractHoverText(Component component, int index) {
        if (index >= component.children().size()) return Component.empty();

        return clearComponent(component.children().get(index));
    }

    private Component clearComponent(Component component) {
        return component.style(Style.empty()).children(List.of());
    }

    private HoverEvent<?> findFirstHoverEvent(Component component) {
        if (component.hoverEvent() != null) return component.hoverEvent();

        if (component instanceof TranslatableComponent translatableComponent) {
            for (TranslationArgument translationArgument : translatableComponent.arguments()) {
                HoverEvent<?> hoverEvent = findFirstHoverEvent(translationArgument.asComponent());
                if (hoverEvent != null) return hoverEvent;
            }
        }

        for (Component children : component.children()) {
            if (children.hoverEvent() != null) return component.hoverEvent();
        }

        return null;
    }

    private void sendPersonalDeath(FPlayer fPlayer, Component component) {
        taskScheduler.runSync(() -> {
            int entityId = platformPlayerAdapter.getEntityId(fPlayer);

            PacketWrapper<?> wrapper = packetProvider.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_17)
                    ? new WrapperPlayServerDeathCombatEvent(entityId, null, component)
                    : new WrapperPlayServerCombatEvent(Combat.ENTITY_DEAD, entityId, -1, component);

            packetSender.send(fPlayer, wrapper, config().cancelDefaultDeathScreen());
        });
    }
}
