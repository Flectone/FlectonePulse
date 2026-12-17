package net.flectone.pulse.module.integration.telegram.sender;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.dispatcher.MessageDispatcher;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FEntity;
import net.flectone.pulse.model.event.EventMetadata;
import net.flectone.pulse.model.event.IntegrationMessageFormat;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.model.value.Pair;
import net.flectone.pulse.model.value.Range;
import net.flectone.pulse.module.integration.telegram.TelegramModule;
import net.flectone.pulse.module.integration.telegram.extractor.TelegramChatIdExtractor;
import net.flectone.pulse.module.integration.telegram.model.TelegramClient;
import net.flectone.pulse.module.integration.telegram.model.TelegramMessageContext;
import net.flectone.pulse.module.integration.telegram.provider.TelegramClientProvider;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.Tag;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.util.List;
import java.util.function.UnaryOperator;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class TelegramSender {

    private final TelegramModule telegramModule;
    private final TelegramChatIdExtractor telegramChatIdExtractor;
    private final TelegramClientProvider telegramClientProvider;
    private final MessageDispatcher messageDispatcher;
    private final MessagePipeline messagePipeline;
    private final FLogger fLogger;

    public void sendMessage(@NonNull Message message,
                            @NonNull String text) {
        TelegramClient telegramClient = telegramClientProvider.get();
        if (telegramClient == null) return;

        String chatId = telegramChatIdExtractor.extract(message);
        SendMessage.SendMessageBuilder<?, ?> sendMessage = SendMessage
                .builder()
                .chatId(String.valueOf(message.getChatId()))
                .disableNotification(telegramModule.config().disableNotification())
                .protectContent(telegramModule.config().protectContent())
                .text(Strings.CS.replace(text, "<id>", chatId));

        if (message.isTopicMessage()) {
            sendMessage = sendMessage.messageThreadId(message.getMessageThreadId());
        }

        try {
            telegramClient.executeMethod(sendMessage.build());
        } catch (TelegramApiException e) {
            fLogger.warning(e);
        }
    }

    public void sendMessage(@NonNull FEntity sender,
                            @NonNull String messageName,
                            @NonNull UnaryOperator<String> telegramString) {
        TelegramClient telegramClient = telegramClientProvider.get();
        if (telegramClient == null) return;

        List<String> channels = telegramModule.config().messageChannel().get(messageName);
        if (channels == null) return;
        if (channels.isEmpty()) return;

        Localization.Integration.Telegram localization = telegramModule.localization(telegramClient.sender());
        String message = localization.messageChannel().getOrDefault(messageName, "<final_message>");
        if (StringUtils.isEmpty(message)) return;

        message = telegramString.apply(message);
        if (StringUtils.isEmpty(message)) return;

        for (String chat : channels) {
            String chatId = chat;
            Integer threadId = null;

            if (chat.contains("_")) {
                String[] ids = chat.split("_", 2);
                if (ids.length != 2 || ids[0].isEmpty()) {
                    fLogger.warning("Invalid Telegram chat id: %s", chat);
                    continue;
                }

                try {
                    threadId = Integer.parseInt(ids[1]);
                } catch (NumberFormatException e) {
                    fLogger.warning("Invalid Telegram thread id in %s", e, chat);
                    continue;
                }

                chatId = ids[0];
            }

            SendMessage.SendMessageBuilder<?, ?> sendMessageBuilder = SendMessage.builder()
                    .chatId(chatId)
                    .disableNotification(telegramModule.config().disableNotification())
                    .protectContent(telegramModule.config().protectContent())
                    .text(message);

            if (threadId != null) {
                sendMessageBuilder.messageThreadId(threadId);
            }

            SendMessage sendMessage = sendMessageBuilder.build();

            switch (telegramModule.config().parseMode()) {
                case MARKDOWN -> sendMessage.enableMarkdown(true);
                case MARKDOWN_V2 -> sendMessage.enableMarkdownV2(true);
                case HTML -> sendMessage.enableHtml(true);
            }

            try {
                telegramClient.executeMethod(sendMessage);
            } catch (TelegramApiException e) {
                fLogger.warning(e);
            }
        }
    }

    public void sendMessage(@NonNull String userName,
                            @NonNull String firstName,
                            @NonNull String lastName,
                            @NonNull String chat,
                            @NonNull String chatId,
                            @NonNull String message,
                            @NonNull String role,
                            @Nullable Pair<String, String> reply) {
        TelegramClient telegramClient = telegramClientProvider.get();
        if (telegramClient == null) return;

        messageDispatcher.dispatch(EventMetadata.builder()
                .range(Range.get(Range.Type.PROXY))
                .destination(telegramModule.config().destination())
                .sound(telegramModule.soundOrThrow())
                .messageContext(fResolver -> TelegramMessageContext.builder()
                        .base(MessageContext.builder()
                                .module(telegramModule.name())
                                .sender(telegramClient.sender())
                                .receiver(fResolver)
                                .message(StringUtils.defaultString(telegramModule.localization(fResolver).messageChannel().get(telegramModule.name().name())))
                                .tagResolvers(
                                        messagePipeline.resolver("name", Tag.inserting(Component.text(userName))),
                                        messagePipeline.resolver("user_name", Tag.inserting(Component.text(userName))),
                                        messagePipeline.resolver("first_name", Tag.inserting(Component.text(firstName))),
                                        messagePipeline.resolver("last_name", Tag.inserting(Component.text(lastName))),
                                        messagePipeline.resolver("chat", Tag.inserting(Component.text(chat))),
                                        messagePipeline.resolver("role", Tag.inserting(Component.text(role))),
                                        messagePipeline.messageTag(telegramClient.sender(), fResolver, message),
                                        messagePipeline.resolver("reply", (_, _) -> {
                                            if (reply == null) return MessagePipeline.ReplacementTag.emptyTag();

                                            return Tag.inserting(messagePipeline.build(MessageContext.builder()
                                                    .module(telegramModule.name())
                                                    .sender(telegramClient.sender())
                                                    .receiver(fResolver)
                                                    .message(telegramModule.localization(fResolver).formatReply())
                                                    .flag(MessageFlag.USE_CACHE, false)
                                                    .tagResolvers(
                                                            messagePipeline.resolver("reply_user", Tag.inserting(Component.text(StringUtils.defaultString(reply.getLeft())))),
                                                            messagePipeline.resolver("reply_message", (_, _) -> Tag.selfClosingInserting(messagePipeline.build(MessageContext.builder()
                                                                    .module(telegramModule.name())
                                                                    .sender(telegramClient.sender())
                                                                    .receiver(fResolver)
                                                                    .message(reply.getRight())
                                                                    .flag(MessageFlag.PLAYER_MESSAGE, true)
                                                                    .build()
                                                            )))
                                                    )
                                                    .build()
                                            ));
                                        })
                                )
                                .build()
                        )
                        .string(message)
                        .userName(userName)
                        .firstName(firstName)
                        .lastName(lastName)
                        .chat(chat)
                        .reply(reply)
                        .build()
                )
                .integration(() -> IntegrationMessageFormat.builder()
                        .format(string -> StringUtils.replaceEach(
                                string,
                                new String[]{"<name>", "<user_name>", "<first_name>", "<last_name>", "<chat>", "<role>"},
                                new String[]{userName, userName, firstName, lastName, chat, role}
                        ))
                        .messageNames(List.of(telegramModule.name().name() + "_" + chatId, telegramModule.name().name() + "_" + chat.toUpperCase()))
                        .build()
                )
                .build()
        );
    }

}
