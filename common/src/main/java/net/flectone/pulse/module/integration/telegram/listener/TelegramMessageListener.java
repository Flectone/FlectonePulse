package net.flectone.pulse.module.integration.telegram.listener;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.value.Pair;
import net.flectone.pulse.module.integration.telegram.TelegramModule;
import net.flectone.pulse.module.integration.telegram.execution.dispatcher.TelegramCommandDispatcher;
import net.flectone.pulse.module.integration.telegram.extractor.TelegramChatIdExtractor;
import net.flectone.pulse.module.integration.telegram.model.TelegramClient;
import net.flectone.pulse.module.integration.telegram.provider.TelegramClientProvider;
import net.flectone.pulse.module.integration.telegram.sender.TelegramSender;
import net.flectone.pulse.scheduler.TaskScheduler;
import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.NonNull;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.User;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.util.List;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class TelegramMessageListener implements TelegramEventListener {

    private final TelegramModule telegramModule;
    private final TelegramChatIdExtractor telegramChatIdExtractor;
    private final TelegramCommandDispatcher telegramCommandDispatcher;
    private final TelegramClientProvider telegramClientProvider;
    private final TelegramSender telegramSender;
    private final TaskScheduler taskScheduler;
    private final FLogger fLogger;

    @Override
    public void consume(Update update) {
        if (update.hasMessage()) {
            Message message = update.getMessage();
            taskScheduler.runAsync(() -> handleMessage(message));
        }
    }

    public void handleMessage(@NonNull Message message) {
        TelegramClient telegramClient = telegramClientProvider.get();
        if (telegramClient == null) return;

        // delete telegram bot notification
        if (isNewChatNameMessage(message)) {
            String chatId = telegramChatIdExtractor.extract(message);
            if (telegramModule.localization(FPlayer.UNKNOWN).infoChannel().containsKey(chatId)) {
                try {
                    telegramClient.executeMethod(DeleteMessage.builder()
                            .chatId(String.valueOf(message.getChatId()))
                            .messageId(message.getMessageId())
                            .build()
                    );
                } catch (TelegramApiException e) {
                    fLogger.warning(e);
                }
            }
        }

        if (telegramCommandDispatcher.executeCommand(message)) return;

        String text = message.getText();
        if (text == null) return;

        User author = message.getFrom();
        if (author == null) return;

        // always ignore ourselves
        if (author.getId().equals(telegramClient.id())) return;

        boolean isAnonymousAdmin = message.getSenderChat() != null;
        if (author.getIsBot() && !isAnonymousAdmin && telegramModule.config().ignoreAllBots()) return;

        String chat = message.getChat().getTitle();
        if (chat == null) return;

        Pair<String, String> reply = null;
        if (isRealReply(message)) {
            Message replied = message.getReplyToMessage();
            boolean isRepliedAnonymousAdmin = replied.getSenderChat() != null;
            User user = replied.getFrom();
            if (isRepliedAnonymousAdmin || user != null) {
                String replyUser = isRepliedAnonymousAdmin
                        ? chat
                        : StringUtils.defaultString(user.getUserName(), StringUtils.defaultString(user.getFirstName()));
                String replyText = replied.getText() != null ? replied.getText() : StringUtils.defaultString(replied.getCaption());
                reply = Pair.of(replyUser, replyText);
            }
        }

        String chatId = telegramChatIdExtractor.extract(message);
        List<String> chats = telegramModule.config().messageChannel().get(telegramModule.name().name());
        if (chats == null || !chats.contains(chatId)) return;

        String userName = isAnonymousAdmin ? chat : StringUtils.defaultString(author.getUserName());
        String firstName = isAnonymousAdmin ? chat : author.getFirstName();
        String lastName = isAnonymousAdmin ? chat : StringUtils.defaultString(author.getLastName());
        String userRole = message.getSenderTag();
        if (StringUtils.isEmpty(userRole)) {
            userRole = StringUtils.defaultString(message.getAuthorSignature());
        }

        telegramSender.sendMessage(userName, firstName, lastName, chat, chatId, text, userRole, reply);
    }

    private boolean isRealReply(@NonNull Message message) {
        if (message.getReplyToMessage() == null) {
            return false;
        }

        Message replied = message.getReplyToMessage();

        boolean hasContent = replied.hasText()
                || replied.hasPhoto()
                || replied.hasDocument()
                || replied.hasVideo()
                || replied.getAudio() != null
                || replied.getVoice() != null
                || replied.getSticker() != null;

        boolean isNotTopicCreation = replied.getForumTopicCreated() == null
                && replied.getForumTopicEdited() == null
                && replied.getForumTopicClosed() == null
                && replied.getForumTopicReopened() == null;

        return hasContent && isNotTopicCreation;
    }

    private boolean isNewChatNameMessage(@NonNull Message message) {
        if (message.getNewChatTitle() == null && message.getForumTopicEdited() == null) return false;

        User user = message.getFrom();
        return user != null && user.getIsBot();
    }

}
