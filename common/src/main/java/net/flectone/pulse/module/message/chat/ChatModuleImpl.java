package net.flectone.pulse.module.message.chat;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.config.setting.PermissionSetting;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.IntegrationMessageFormat;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.value.Destination;
import net.flectone.pulse.model.value.Range;
import net.flectone.pulse.module.command.spy.SpyModule;
import net.flectone.pulse.module.integration.IntegrationModule;
import net.flectone.pulse.module.message.bubble.BubbleModule;
import net.flectone.pulse.module.message.chat.listener.ChatProxyMessageListener;
import net.flectone.pulse.module.message.chat.model.Chat;
import net.flectone.pulse.module.message.chat.model.ChatMessageContext;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.registry.ProxyRegistry;
import net.flectone.pulse.platform.sender.CooldownSender;
import net.flectone.pulse.platform.sender.DisableSender;
import net.flectone.pulse.platform.sender.MuteSender;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.flectone.pulse.util.LazyInstance;
import org.apache.commons.lang3.StringUtils;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class ChatModuleImpl implements ChatModule {

    private final FileFacade fileFacade;
    private final FPlayerService fPlayerService;
    private final SocialService socialService;
    private final PermissionChecker permissionChecker;
    private final IntegrationModule integrationModule;
    private final LazyInstance<BubbleModule> bubbleModule;
    private final LazyInstance<SpyModule> spyModule;
    private final TaskScheduler taskScheduler;
    private final MuteSender muteSender;
    private final DisableSender disableSender;
    private final CooldownSender cooldownSender;
    private final MessageDispatcher messageDispatcher;
    private final MessagePipeline messagePipeline;
    private final ProxyRegistry proxyRegistry;
    private final ListenerRegistry listenerRegistry;

    @Override
    public void onEnable() {
        if (proxyRegistry.hasEnabledProxy()) {
            listenerRegistry.register(ChatProxyMessageListener.class);
        }
    }

    @Override
    public Set<PermissionSetting> permissions() {
        Set<PermissionSetting> permissions = new LinkedHashSet<>(ChatModule.super.permissions());
        permissions.addAll(permission().types().values());
        permissions.addAll(permission().types().values().stream().map(Permission.Message.Chat.Type::sound).toList());
        permissions.addAll(permission().types().values().stream().map(Permission.Message.Chat.Type::cooldownBypass).toList());
        return Collections.unmodifiableSet(permissions);
    }

    @Override
    public ModuleName name() {
        return ModuleName.MESSAGE_CHAT;
    }

    @Override
    public Message.Chat config() {
        return fileFacade.message().chat();
    }

    @Override
    public Permission.Message.Chat permission() {
        return fileFacade.permission().message().chat();
    }

    @Override
    public Localization.Message.Chat localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).message().chat();
    }

    @Override
    public void handleChatEvent(FPlayer fPlayer, String rawString, Runnable cancelEvent, BiConsumer<String, Boolean> successEvent) {
        if (muteSender.sendIfMuted(fPlayer)) {
            cancelEvent.run();
            return;
        }

        if (disableSender.sendIfDisabled(fPlayer, fPlayer, name())) {
            cancelEvent.run();
            return;
        }

        Chat playerChat = getPlayerChat(fPlayer, rawString);
        if (playerChat.config() == null || !playerChat.config().enable()) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullChat())
                            .build()
                    )
                    .build()
            );

            cancelEvent.run();
            return;
        }

        if (cooldownSender.sendIfCooldown(fPlayer, playerChat.cooldown(), this.getClass().getName() + playerChat.name())) {
            cancelEvent.run();
            return;
        }

        String playerMessage = rawString;

        String trigger = playerChat.config().trigger();
        if (!StringUtils.isEmpty(trigger) && playerMessage.startsWith(trigger)) {
            playerMessage = playerMessage.substring(trigger.length()).trim();
        }

        Range chatRange = playerChat.config().range();

        // in local chat you can mention it too,
        // but I don't want to full support InteractiveChat
        playerMessage = chatRange.is(Range.Type.PROXY)
                || chatRange.is(Range.Type.SERVER)
                || chatRange.is(Range.Type.WORLD_NAME)
                || chatRange.is(Range.Type.WORLD_TYPE)
                ? integrationModule.checkMention(fPlayer, playerMessage)
                : playerMessage;

        successEvent.accept(playerMessage, playerChat.config().cancel());

        sendMessage(fPlayer, rawString, playerMessage, playerChat);
    }

    @Override
    public void sendMessage(FPlayer fPlayer, String rawString, String playerMessage, Chat playerChat) {
        String chatName = playerChat.name();
        if (chatName == null) return;

        Set<FPlayer> receivers = messageDispatcher.dispatch(EventMetadata.builder()
                .range(playerChat.config().range())
                .filter(permissionFilter(chatName))
                .destination(playerChat.config().destination())
                .sound(playerChat.sound())
                .messageContext(fResolver -> ChatMessageContext.builder()
                        .base(MessageContext.builder()
                                .module(this.name())
                                .sender(fPlayer)
                                .receiver(fResolver)
                                .message(StringUtils.defaultString(localization(fResolver).types().get(chatName)))
                                .tagResolver(messagePipeline.messageTag(fPlayer, fResolver, playerMessage))
                                .build()
                        )
                        .string(playerMessage)
                        .chat(playerChat)
                        .build()
                )
                .proxy(dataOutputStream -> {
                    dataOutputStream.writeUTF(chatName);
                    dataOutputStream.writeUTF(playerMessage);
                })
                .integration(() -> IntegrationMessageFormat.builder()
                        .messageNames(List.of(name() + "_" + chatName.toUpperCase()))
                        .build()
                )
                .build()
        );

        // send null receiver message
        if (playerChat.config().destination().type() != Destination.Type.CHAT) {
            checkReceiversLater(fPlayer, receivers, playerChat);
        } else {
            taskScheduler.runAsyncLater(() -> checkReceiversLater(fPlayer, receivers, playerChat), 1L);
        }

        // receivers can be empty due to proxy mode
        Set<FPlayer> receiversWithSender = new HashSet<>(receivers);
        receiversWithSender.add(fPlayer);

        // send to spy module
        spyModule.get().checkChat(fPlayer, chatName, playerMessage, receiversWithSender);

        // send to bubble module
        bubbleModule.get().add(fPlayer, rawString, playerMessage, receiversWithSender);
    }

    @Override
    public Predicate<FPlayer> permissionFilter(String chatName) {
        return fReceiver -> permissionChecker.check(fReceiver, permission().types().get(chatName));
    }

    private void checkReceiversLater(FPlayer fPlayer, Set<FPlayer> localReceivers, Chat playerChat) {
        if (!playerChat.config().nullReceiver().enable()) return;
        if (localReceivers.stream().anyMatch(filterReceivers(fPlayer, playerChat.name()))) return;

        if (playerChat.config().range().is(Range.Type.BLOCKS) || noGlobalReceiversFor(fPlayer, playerChat.name())) {
            messageDispatcher.dispatch(EventMetadata.builder()
                    .destination(playerChat.config().nullReceiver().destination())
                    .messageContext(fResolver -> MessageContext.builder()
                            .module(ModuleName.ERROR)
                            .sender(fPlayer)
                            .receiver(fResolver)
                            .message(localization(fResolver).nullReceiver())
                            .build()
                    )
                    .build()
            );
        }
    }

    private boolean noGlobalReceiversFor(FPlayer fPlayer, String chatName) {
        return fPlayerService.getOnlineFPlayers()
                .stream()
                .filter(filterReceivers(fPlayer, chatName))
                .noneMatch(fReceiver -> !socialService.isIgnored(fReceiver, fPlayer) && socialService.isSetting(fReceiver, ModuleName.MESSAGE_CHAT));
    }

    private Predicate<FPlayer> filterReceivers(FPlayer fPlayer, String chatName) {
        return fReceiver -> {
            if (fReceiver.isUnknown() || fReceiver.isConsole()) return false;
            if (fReceiver.equals(fPlayer)) return false;
            if (!socialService.canSeeVanished(fReceiver, fPlayer)) return false;

            return permissionFilter(chatName).test(fReceiver);
        };
    }

    private Chat getPlayerChat(FPlayer fPlayer, String eventMessage) {
        String returnedChatName = socialService.getSetting(fPlayer, SettingText.CHAT_NAME);
        Message.Chat.Type playerChat = config().types().get(returnedChatName);
        Permission.Message.Chat.Type chatPermission = permission().types().get(returnedChatName);

        // if that chat *does* have a trigger, return it
        if (playerChat != null && playerChat.enable() && !StringUtils.isEmpty(playerChat.trigger()) && permissionChecker.check(fPlayer, chatPermission)) {
            return new Chat(returnedChatName, playerChat, chatPermission);
        }

        playerChat = null;
        returnedChatName = null;
        int priority = Integer.MIN_VALUE;

        for (Map.Entry<String, Message.Chat.Type> entry : config().types().entrySet()) {
            Message.Chat.Type chat = entry.getValue();
            String chatName = entry.getKey();

            if (!chat.enable()) continue;
            if (chat.trigger() != null
                    && !chat.trigger().isEmpty()
                    && !eventMessage.startsWith(chat.trigger())) continue;
            if (eventMessage.equals(chat.trigger())) continue;

            if (chat.priority() <= priority) continue;
            if (!permissionChecker.check(fPlayer, permission().types().get(chatName))) continue;

            playerChat = chat;
            priority = chat.priority();
            returnedChatName = chatName;
        }

        return new Chat(returnedChatName, playerChat, permission().types().get(returnedChatName));
    }
}