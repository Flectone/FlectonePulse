package net.flectone.pulse.pipeline;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.inject.Provider;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.flectone.minimessage.ZeroMiniMessage;
import net.flectone.minimessage.ZeroMiniMessageProperties;
import net.flectone.pulse.dispatcher.EventDispatcher;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.Event;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.serializer.ComponentSerializerImpl;
import net.flectone.pulse.util.LazyInstance;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;

public final class MessagePipelineTestFixture {

    private MessagePipelineTestFixture() {
    }

    @SuppressWarnings("unchecked")
    public static MessagePipelineImpl createPipeline(
            ComponentSerializerImpl serializer,
            PlatformPlayerAdapter playerAdapter,
            Function<Event, Event> dispatcherHandler
    ) {
        return createPipeline(serializer, playerAdapter, dispatcherHandler, true);
    }

    @SuppressWarnings("unchecked")
    public static MessagePipelineImpl createPipeline(
            ComponentSerializerImpl serializer,
            PlatformPlayerAdapter playerAdapter,
            Function<Event, Event> dispatcherHandler,
            boolean zeroMiniMessageEnabled
    ) {
        EventDispatcher dispatcher = mock(EventDispatcher.class);
        given(dispatcher.dispatch(any(Event.class))).willAnswer(inv -> dispatcherHandler.apply(inv.getArgument(0)));

        MiniMessage miniMessage = zeroMiniMessageEnabled
                ? MiniMessage.miniMessage()
                : MiniMessage.builder().tags(net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.empty()).build();
        Provider<Optional<ZeroMiniMessage>> zeroMiniMessageProvider = () -> zeroMiniMessageEnabled
                ? Optional.of(ZeroMiniMessage.builder()
                        .miniMessage(miniMessage)
                        .tags(StandardTags.defaults())
                        .properties(ZeroMiniMessageProperties.fromEnvironment())
                        .build()
                )
                : Optional.empty();

        LazyInstance<PlatformPlayerAdapter> lazyAdapter = mock(LazyInstance.class);
        given(lazyAdapter.get()).willReturn(playerAdapter);

        return new MessagePipelineImpl(
                mock(FLogger.class),
                miniMessage,
                dispatcher,
                serializer,
                zeroMiniMessageProvider,
                lazyAdapter,
                Caffeine.newBuilder().build(),
                Caffeine.newBuilder().build()
        );
    }

    public static FPlayer mockPlayer(String name, boolean unknown, boolean online) {
        FPlayer player = mock(FPlayer.class);
        given(player.name()).willReturn(name);
        given(player.uuid()).willReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        given(player.isUnknown()).willReturn(unknown);
        given(player.isOnline()).willReturn(online);
        given(player.isConsole()).willReturn(false);
        return player;
    }

    public static ClickEvent<?> findFirstClickEvent(Component component) {
        if (component.clickEvent() != null) {
            return component.clickEvent();
        }

        for (Component child : component.children()) {
            ClickEvent<?> found = findFirstClickEvent(child);
            if (found != null) {
                return found;
            }
        }

        return null;
    }
}
