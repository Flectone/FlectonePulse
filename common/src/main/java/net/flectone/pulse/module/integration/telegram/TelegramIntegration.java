package net.flectone.pulse.module.integration.telegram;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Integration;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.module.integration.FIntegration;
import net.flectone.pulse.module.integration.telegram.listener.TelegramMessageListener;
import net.flectone.pulse.module.integration.telegram.model.TelegramClient;
import net.flectone.pulse.module.integration.telegram.provider.TelegramClientProvider;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.util.LazyInstance;
import org.jspecify.annotations.NonNull;
import org.telegram.telegrambots.meta.api.methods.botapimethods.BotApiMethod;
import org.telegram.telegrambots.meta.api.methods.forum.EditForumTopic;
import org.telegram.telegrambots.meta.api.methods.groupadministration.SetChatTitle;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class TelegramIntegration implements FIntegration {

    private final AtomicLong taskGeneration = new AtomicLong(0);

    private final TelegramModule telegramModule;
    private final TelegramClientProvider telegramClientProvider;
    private final MessagePipeline messagePipeline;
    private final TaskScheduler taskScheduler;
    private final LazyInstance<TelegramMessageListener> telegramMessageListener;

    @Getter private final FLogger fLogger;

    @Override
    public String getIntegrationName() {
        return "Telegram";
    }

    public long requestHook() {
        return taskGeneration.incrementAndGet();
    }

    @Override
    public void hook() {
        hook(requestHook());
    }

    public void hook(long taskId) {
        if (taskGeneration.get() != taskId) return;

        try {
            TelegramClient telegramClient = telegramClientProvider.create();
            if (telegramClient == null) return;

            if (taskGeneration.get() != taskId) {
                telegramClientProvider.dispose();
                return;
            }

            // register listener
            telegramClient.registerListener(telegramMessageListener.get());

            Integration.ChannelInfo channelInfo = telegramModule.config().channelInfo();

            if (channelInfo.enable() && channelInfo.ticker().enable()) {
                long period = channelInfo.ticker().period();
                taskScheduler.runAsyncTimer(this::updateChannelInfo, period, period);
                updateChannelInfo();
            }

            logHook();
        } catch (Exception e) {
            telegramClientProvider.dispose();
            logHookFailed(e);
        }
    }

    public long cancelPendingHook() {
        return taskGeneration.incrementAndGet();
    }

    @Override
    public void unhook() {
        cancelPendingHook();
        disconnect();
    }

    public void disconnect() {
        TelegramClient telegramClient = telegramClientProvider.get();

        telegramClientProvider.dispose();

        if (telegramClient == null) return;

        logUnhook();
    }

    public void updateChannelInfo() {
        taskScheduler.runAsync(telegramModule.name(), () -> {
            TelegramClient telegramClient = telegramClientProvider.get();
            if (telegramClient == null) return;
            if (!telegramModule.config().channelInfo().enable()) return;

            Localization.Integration.Telegram localization = telegramModule.localization(FPlayer.UNKNOWN);
            for (Map.Entry<String, String> entry : localization.infoChannel().entrySet()) {
                BotApiMethod<?> botApiMethod;

                String chatId = entry.getKey();
                if (chatId.contains("_")) {
                    String[] ids = chatId.split("_", 2);
                    if (ids.length != 2) continue;

                    int threadId;
                    try {
                        Long.parseLong(ids[0]);
                        threadId = Integer.parseInt(ids[1]);
                    } catch (NumberFormatException _) {
                        continue;
                    }

                    botApiMethod = EditForumTopic.builder()
                            .chatId(ids[0])
                            .messageThreadId(threadId)
                            .name(getNewChatName(entry.getValue()))
                            .build();
                } else {
                    botApiMethod = SetChatTitle.builder()
                            .chatId(chatId)
                            .title(getNewChatName(entry.getValue()))
                            .build();
                }

                try {
                    telegramClient.executeMethod(botApiMethod);
                } catch (TelegramApiException e) {
                    fLogger.warning(e);
                }
            }
        });
    }

    @NonNull
    private String getNewChatName(@NonNull String value) {
        return messagePipeline.buildPlain(MessageContext.builder()
                .module(telegramModule.name())
                .message(value)
                .build()
        );
    }

}
