package net.flectone.pulse.module.message.format.moderation.delete;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.Permission;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.module.message.format.moderation.delete.listener.PulseDeleteListener;
import net.flectone.pulse.module.message.format.moderation.delete.model.HistoryMessage;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.sender.MessageSender;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import org.apache.commons.lang3.Strings;

import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class DeleteModuleImpl implements DeleteModule {

    private final Map<UUID, List<HistoryMessage>> playersHistory = new ConcurrentHashMap<>();

    // only for skipping FlectonePulse messages
    private final Map<UUID, Deque<Object>> cachedComponents = new ConcurrentHashMap<>();

    private final FileFacade fileFacade;
    private final ListenerRegistry listenerRegistry;
    private final MessagePipeline messagePipeline;
    private final FPlayerService fPlayerService;
    private final MessageSender messageSender;
    private final ModuleController moduleController;
    private final SocialService socialService;

    @Override
    public void onEnable() {
        listenerRegistry.register(PulseDeleteListener.class);
    }

    @Override
    public void onDisable() {
        playersHistory.clear();
        cachedComponents.clear();
    }

    @Override
    public ModuleName name() {
        return ModuleName.MESSAGE_FORMAT_MODERATION_DELETE;
    }

    @Override
    public Message.Format.Moderation.Delete config() {
        return fileFacade.message().format().moderation().delete();
    }

    @Override
    public Permission.Message.Format.Moderation.Delete permission() {
        return fileFacade.permission().message().format().moderation().delete();
    }

    @Override
    public Localization.Message.Format.Moderation.Delete localization(FPlayer fPlayer) {
        return fileFacade.localization(socialService.getSetting(fPlayer, SettingText.LOCALE)).message().format().moderation().delete();
    }

    @Override
    public void clearHistory(FPlayer fPlayer) {
        playersHistory.remove(fPlayer.uuid());
        cachedComponents.remove(fPlayer.uuid());
    }

    @Override
    public MessageContext addTag(MessageContext messageContext, UUID messageUUID) {
        FEntity sender = messageContext.sender();
        FPlayer receiver = messageContext.receiver();
        if (moduleController.isDisabledFor(this, receiver)) return messageContext;

        return messageContext.addTagResolver(messagePipeline.resolver(MessagePipeline.ReplacementTag.DELETE.getTagName(), (_, _) -> {
            String placeholder = Strings.CS.replace(
                    localization(receiver).placeholder(),
                    "<uuid>",
                    messageUUID.toString()
            );

            Component componentPlaceholder = messagePipeline.build(MessageContext.builder()
                    .module(this.name())
                    .sender(sender)
                    .receiver(receiver)
                    .message(placeholder)
                    .flags(
                            new MessageFlag[]{MessageFlag.MENTION_MODULE, MessageFlag.INTERACTIVE_CHAT_COMPAT, MessageFlag.QUESTIONANSWER_MODULE, MessageFlag.DELETE_MODULE, MessageFlag.PLAYER_MESSAGE},
                            new boolean[]{false, false, false, false, false}
                    )
                    .build()
            );

            return Tag.selfClosingInserting(componentPlaceholder);
        }));
    }

    @Override
    public void save(FPlayer receiver, UUID messageUUID, Component component, boolean needToCache) {
        // skip unknown
        if (receiver.isUnknown()) return;
        // skip offline history
        if (!receiver.isOnline()) return;

        int historyLength = config().historyLength();
        if (historyLength <= 0) return;

        UUID playerUUID = receiver.uuid();
        HistoryMessage historyMessage = new HistoryMessage(messageUUID, component);

        List<HistoryMessage> history = playersHistory.computeIfAbsent(playerUUID, _ -> new CopyOnWriteArrayList<>());
        while (history.size() >= historyLength) {
            try {
                history.removeFirst();
            } catch (NoSuchElementException | IndexOutOfBoundsException _) {
                break;
            }
        }

        history.add(historyMessage);

        if (needToCache) {
            Deque<Object> cache = cachedComponents.computeIfAbsent(playerUUID, _ -> new ConcurrentLinkedDeque<>());
            cache.addLast(normalize(component));
            int maxCache = Math.max(historyLength * 2, 100);
            while (cache.size() > maxCache) {
                cache.pollFirst();
            }
        }
    }

    @Override
    public boolean isCached(FPlayer receiver, Component component) {
        Deque<Object> components = cachedComponents.get(receiver.uuid());
        if (components == null || components.isEmpty()) return false;

        return components.contains(normalize(component));
    }

    @Override
    public void removeCache(FPlayer receiver, Component component) {
        Deque<Object> components = cachedComponents.get(receiver.uuid());
        if (components == null || components.isEmpty()) return;

        components.remove(normalize(component));
    }

    @Override
    public boolean remove(FEntity sender, UUID messageUUID) {
        if (moduleController.isDisabledFor(this, sender)) return false;
        if (messageUUID == null) return false;

        List<Map.Entry<UUID, List<HistoryMessage>>> entryToDelete = playersHistory.entrySet().stream()
                .filter(entry -> entry.getValue()
                        .stream()
                        .anyMatch(historyMessage -> historyMessage.uuid().equals(messageUUID))
                )
                .toList();

        if (entryToDelete.isEmpty()) return false;

        entryToDelete.forEach(entry -> {
            UUID receiver = entry.getKey();
            List<HistoryMessage> history = entry.getValue();

            FPlayer fReceiver = fPlayerService.getFPlayer(receiver);
            String format = localization(fReceiver).format();
            if (format.isBlank()) {
                history.removeIf(historyMessage -> historyMessage.uuid().equals(messageUUID));
            } else {
                Component removedComponent = messagePipeline.build(MessageContext.builder()
                        .module(this.name())
                        .sender(sender)
                        .receiver(fReceiver)
                        .message(format)
                        .build()
                );

                history.replaceAll(historyMessage -> messageUUID.equals(historyMessage.uuid())
                        ? new HistoryMessage(messageUUID, removedComponent)
                        : historyMessage
                );
            }

            sendUpdate(receiver);
        });

        return true;
    }

    @Override
    public Object normalize(Component component) {
        return component;
    }

    @Override
    public void sendUpdate(UUID receiver) {
        List<HistoryMessage> history = playersHistory.get(receiver);
        if (history == null) return;

        FPlayer fPlayer = fPlayerService.getFPlayer(receiver);

        // empty messages
        for (int i = history.size(); i < config().historyLength(); i++) {
            messageSender.sendMessage(fPlayer, Component.newline(), true);
        }

        history.forEach(historyMessage ->
                messageSender.sendMessage(fPlayer, historyMessage.component(), true)
        );
    }
}
