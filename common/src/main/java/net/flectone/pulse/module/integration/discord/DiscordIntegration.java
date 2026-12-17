package net.flectone.pulse.module.integration.discord;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import discord4j.common.util.Snowflake;
import discord4j.discordjson.json.ChannelModifyRequest;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Integration;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.module.integration.FIntegration;
import net.flectone.pulse.module.integration.discord.listener.DiscordMessageListener;
import net.flectone.pulse.module.integration.discord.model.DiscordClient;
import net.flectone.pulse.module.integration.discord.parser.DiscordSnowflakeParser;
import net.flectone.pulse.module.integration.discord.provider.DiscordClientProvider;
import net.flectone.pulse.module.integration.discord.service.DiscordWebhookService;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.util.LazyInstance;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class DiscordIntegration implements FIntegration {

    private final AtomicLong taskGeneration = new AtomicLong(0);

    private final TaskScheduler taskScheduler;
    private final MessagePipeline messagePipeline;
    private final DiscordModule discordModule;
    private final DiscordWebhookService discordWebhookService;
    private final DiscordSnowflakeParser discordSnowflakeParser;
    private final DiscordClientProvider discordClientProvider;
    private final LazyInstance<DiscordMessageListener> discordMessageListener;

    @Getter private final FLogger fLogger;

    @Override
    public String getIntegrationName() {
        return "Discord";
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
            DiscordClient discordClient = discordClientProvider.create();
            if (discordClient == null) return;

            if (taskGeneration.get() != taskId) {
                discordClientProvider.dispose();
                return;
            }

            Integration.ChannelInfo channelInfo = discordModule.config().channelInfo();

            if (channelInfo.enable() && channelInfo.ticker().enable()) {
                long period = channelInfo.ticker().period();
                taskScheduler.runAsyncTimer(this::updateChannelInfo, period, period);
                updateChannelInfo();
            }

            DiscordMessageListener discordMessageListenerInstance = discordMessageListener.get();
            if (!discordModule.config().messageChannel().isEmpty()) {
                discordClient.gateway().getEventDispatcher()
                        .on(discordMessageListenerInstance.getEventType())
                        .flatMap(discordMessageListenerInstance::execute)
                        .subscribe(null, fLogger::warning);
            }

            discordWebhookService.initialize();

            logHook();
        } catch (Exception e) {
            discordClientProvider.dispose();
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
        DiscordClient discordClient = discordClientProvider.get();

        discordClientProvider.dispose();

        if (discordClient == null) return;

        discordWebhookService.clearAll();

        logUnhook();
    }

    private void updateChannelInfo() {
        taskScheduler.runAsync(discordModule.name(), () -> {
            DiscordClient discordClient = discordClientProvider.get();
            if (discordClient == null) return;
            if (!discordModule.config().channelInfo().enable()) return;

            Localization.Integration.Discord localization = discordModule.localization(FPlayer.UNKNOWN);
            for (Map.Entry<String, String> entry : localization.infoChannel().entrySet()) {
                Optional<Snowflake> optionalSnowflake = discordSnowflakeParser.parse(entry.getKey());
                if (optionalSnowflake.isEmpty()) continue;

                discordClient.gateway().getChannelById(optionalSnowflake.get())
                        .flatMap(channel -> channel.getRestChannel().modify(ChannelModifyRequest.builder().name(messagePipeline.buildPlain(MessageContext.builder()
                                .module(discordModule.name())
                                .sender(discordClient.sender())
                                .message(entry.getValue())
                                .build()
                        )).build(), null))
                        .subscribe(null, fLogger::warning);
            }
        });
    }

}