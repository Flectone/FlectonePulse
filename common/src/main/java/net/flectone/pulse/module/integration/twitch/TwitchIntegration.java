package net.flectone.pulse.module.integration.twitch;

import com.github.philippheuer.events4j.core.EventManager;
import com.github.twitch4j.chat.TwitchChat;
import com.github.twitch4j.events.ChannelGoLiveEvent;
import com.github.twitch4j.events.ChannelGoOfflineEvent;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.flectone.pulse.config.Integration;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.module.integration.FIntegration;
import net.flectone.pulse.module.integration.twitch.listener.TwitchMessageListener;
import net.flectone.pulse.module.integration.twitch.model.TwitchClient;
import net.flectone.pulse.module.integration.twitch.provider.TwitchClientProvider;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.scheduler.TaskScheduler;
import net.flectone.pulse.util.LazyInstance;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Singleton
@RequiredArgsConstructor(onConstructor = @__(@Inject))
public class TwitchIntegration implements FIntegration {

    private final AtomicLong taskGeneration = new AtomicLong(0);

    private final TwitchModule twitchModule;
    private final TwitchClientProvider twitchClientProvider;
    private final PlatformServerAdapter platformServerAdapter;
    private final TaskScheduler taskScheduler;
    private final LazyInstance<TwitchMessageListener> twitchMessageListener;

    @Getter private final FLogger fLogger;

    @Override
    public String getIntegrationName() {
        return "Twitch";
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
            TwitchClient twitchClient = twitchClientProvider.create();
            if (twitchClient == null) return;

            if (taskGeneration.get() != taskId) {
                twitchClientProvider.dispose();
                return;
            }

            Integration.Twitch integration = twitchModule.config();
            for (List<String> channels : integration.messageChannel().values()) {
                for (String channel : channels) {
                    TwitchChat twitchChat = twitchClient.client().getChat();
                    if (!twitchChat.isChannelJoined(channel)) {
                        twitchChat.joinChannel(channel);
                    }
                }
            }

            for (String channel : integration.channelAction().keySet()) {
                twitchClient.client().getClientHelper().enableStreamEventListener(channel);
            }

            EventManager eventManager = twitchClient.client().getEventManager();

            // online action
            eventManager.onEvent(ChannelGoLiveEvent.class, event -> {
                String channelName = event.getChannel().getName();

                Integration.Twitch.Channel channel = integration.channelAction().get(channelName);
                if (channel == null || channel.online().isEmpty()) return;

                channel.online().forEach(platformServerAdapter::dispatchCommand);
            });

            // offline action
            eventManager.onEvent(ChannelGoOfflineEvent.class, event -> {
                String channelName = event.getChannel().getName();

                Integration.Twitch.Channel channel = integration.channelAction().get(channelName);
                if (channel == null || channel.offline().isEmpty()) return;

                channel.offline().forEach(platformServerAdapter::dispatchCommand);
            });

            if (!integration.messageChannel().isEmpty()) {
                TwitchMessageListener twitchMessageListenerInstance = twitchMessageListener.get();

                eventManager.onEvent(twitchMessageListenerInstance.getEventType(), channelMessageEvent ->
                        taskScheduler.runAsync(() -> twitchMessageListenerInstance.execute(channelMessageEvent))
                );
            }

            logHook();
        } catch (Exception e) {
            twitchClientProvider.dispose();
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
        TwitchClient twitchClient = twitchClientProvider.get();

        twitchClientProvider.dispose();

        if (twitchClient == null) return;

        logUnhook();
    }
}
