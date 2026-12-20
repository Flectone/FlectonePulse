package net.flectone.pulse.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import com.google.gson.Gson;
import java.util.concurrent.atomic.AtomicInteger;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.MessageFormattedEvent;
import net.flectone.pulse.model.event.message.MessageFormattingEvent;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.serializer.ComponentSerializerImpl;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MessagePipelineImpl integration")
class MessagePipelineImplIntegrationTest {

    private final ComponentSerializerImpl serializer = new ComponentSerializerImpl(new Gson());

    private PlatformPlayerAdapter playerAdapter;
    private FPlayer player;

    @BeforeEach
    void setUp() {
        this.playerAdapter = mock(PlatformPlayerAdapter.class);
        this.player = MessagePipelineTestFixture.mockPlayer("Alice", false, true);
    }

    @Test
    @DisplayName("should cache formatted component when USE_CACHE is true and rebuild when false")
    void shouldCacheFormattedComponentAndBypassWhenUncached() {
        // given
        AtomicInteger formattingCount = new AtomicInteger();
        AtomicInteger formattedCount = new AtomicInteger();
        MessagePipelineImpl pipeline = MessagePipelineTestFixture.createPipeline(serializer, playerAdapter, event -> {
            if (event instanceof MessageFormattingEvent formattingEvent) {
                formattingCount.incrementAndGet();
                return formattingEvent;
            }

            if (event instanceof MessageFormattedEvent formattedEvent) {
                formattedCount.incrementAndGet();
                return formattedEvent;
            }

            return event;
        });

        MessageContext cachedCtx = MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message("<green>Hello cached")
                .flag(MessageFlag.USE_CACHE, true)
                .build();

        // when
        Component firstCached = pipeline.build(cachedCtx);
        Component secondCached = pipeline.build(cachedCtx);

        // then
        assertEquals("Hello cached", serializer.toPlain(firstCached));
        assertEquals("Hello cached", serializer.toPlain(secondCached));
        assertEquals(1, formattingCount.get());
        assertEquals(2, formattedCount.get());

        // when
        MessageContext uncachedCtx = cachedCtx.addFlag(MessageFlag.USE_CACHE, false);
        pipeline.build(uncachedCtx);
        pipeline.build(uncachedCtx);

        // then
        assertEquals(3, formattingCount.get());
    }

    @Test
    @DisplayName("should strip disabled tags for system messages while preserving literal tags in player messages")
    void shouldStripDisabledTagsOnlyForSystemMessages() {
        // given
        MessagePipelineImpl pipeline = MessagePipelineTestFixture.createPipeline(serializer, playerAdapter, event -> event);
        MessageContext systemStrip = MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message("Before <delete> After")
                .flag(MessageFlag.REMOVE_DISABLED_TAGS, true)
                .flag(MessageFlag.PLAYER_MESSAGE, false)
                .build();

        // when
        String systemResult = serializer.toPlain(pipeline.build(systemStrip));
        String playerResult = serializer.toPlain(pipeline.build(systemStrip.addFlag(MessageFlag.PLAYER_MESSAGE, true)));

        // then
        assertEquals("Before  After", systemResult);
        assertEquals("Before <delete> After", playerResult);
    }

    @Test
    @DisplayName("should switch RUN_COMMAND to CUSTOM click action only when player supports custom clicks")
    void shouldSwitchRunCommandToCustomWhenSupported() {
        // given
        MessagePipelineImpl pipeline = MessagePipelineTestFixture.createPipeline(serializer, playerAdapter, event -> event);

        // when
        given(playerAdapter.supportsCustomClick(player.uuid())).willReturn(true);
        Component customClick = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message("<click:run_command:'/say \"hi\"'>Click</click>")
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        given(playerAdapter.supportsCustomClick(player.uuid())).willReturn(false);
        Component standardClick = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message("<click:run_command:'/help'>Click</click>")
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        // then
        ClickEvent<?> clickEvent = MessagePipelineTestFixture.findFirstClickEvent(customClick);
        assertNotNull(clickEvent);
        assertEquals(ClickEvent.Action.CUSTOM, clickEvent.action());
        ClickEvent<?> standardEvent = MessagePipelineTestFixture.findFirstClickEvent(standardClick);
        assertNotNull(standardEvent);
        assertEquals(ClickEvent.Action.RUN_COMMAND, standardEvent.action());
    }

    @Test
    @DisplayName("should preserve open color tags in buildStandard and evaluate CachingTagResolver once")
    void shouldPreserveOpenColorTagsAndEvaluateResolverOnce() {
        // given
        MessagePipelineImpl pipeline = MessagePipelineTestFixture.createPipeline(serializer, playerAdapter, event -> event);
        AtomicInteger resolverCalls = new AtomicInteger();
        TagResolver stateful = pipeline.resolver("once", (_, _) -> {
            int count = resolverCalls.incrementAndGet();
            return Tag.selfClosingInserting(Component.text("v" + count));
        });

        // when
        String standard = pipeline.buildStandard(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message("<red>Prefix ")
                .build());
        Component evaluated = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message("Result=<once>")
                .tagResolver(stateful)
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        // then
        assertTrue(standard.contains("<red>"));
        assertEquals("Result=v1", serializer.toPlain(evaluated));
        assertEquals(1, resolverCalls.get());
    }

    @Test
    @DisplayName("should convert legacy color codes while leaving plain text unchanged")
    void shouldConvertLegacyColorCodes() {
        // given
        MessagePipelineImpl pipeline = MessagePipelineTestFixture.createPipeline(serializer, playerAdapter, event -> event);

        // when
        String plain = pipeline.convertLegacy("plain text");
        String legacy = pipeline.convertLegacy("&aGreen");

        // then
        assertEquals("plain text", plain);
        assertTrue(legacy.contains("<green>"));
    }
}
