package net.flectone.pulse.module.message.format.uniform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.retrooper.packetevents.protocol.chat.ChatTypes;
import com.github.retrooper.packetevents.protocol.chat.message.ChatMessage;
import com.github.retrooper.packetevents.protocol.chat.message.ChatMessage_v1_19_3;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.score.FixedScoreFormat;
import com.github.retrooper.packetevents.protocol.score.ScoreFormat;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerTeams;
import java.util.List;
import java.util.Optional;
import net.flectone.pulse.PacketEventsTestFixture;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.message.format.converter.LegacyMessageConverter;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.serializer.ComponentSerializer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.TranslationArgument;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayName("MinecraftUniformModule")
class MinecraftUniformModuleTest {

    private FileFacade fileFacade;
    private Cache<Component, Boolean> formattedCache;
    private LegacyMessageConverter legacyConverter;
    private ComponentSerializer componentSerializer;
    private MinecraftUniformModule module;
    private FPlayer receiver;

    @BeforeAll
    static void installPacketEvents() {
        PacketEventsTestFixture.ensureInstalled();
    }

    @BeforeEach
    void setUp() {
        this.fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        this.formattedCache = Caffeine.newBuilder().build();
        this.legacyConverter = mock(LegacyMessageConverter.class);
        this.componentSerializer = mock(ComponentSerializer.class);
        this.module = new MinecraftUniformModule(
                fileFacade,
                mock(ListenerRegistry.class),
                formattedCache,
                legacyConverter,
                componentSerializer
        );
        this.receiver = mock(FPlayer.class);

        given(componentSerializer.fromJson(any())).willAnswer(inv ->
                GsonComponentSerializer.gson().deserialize(inv.getArgument(0))
        );
        given(componentSerializer.toJson(any(Component.class))).willAnswer(inv ->
                GsonComponentSerializer.gson().serialize(inv.getArgument(0))
        );
        given(componentSerializer.toPlain(any())).willAnswer(inv ->
                PlainTextComponentSerializer.plainText().serialize(inv.getArgument(0))
        );
    }

    @Nested
    @DisplayName("component formatting and JSON sanitization")
    class ComponentFormattingSpec {

        @Test
        @DisplayName("should skip already-formatted components via cache deduplication")
        void shouldSkipAlreadyFormattedComponentsViaCacheDedup() {
            // given
            Component alreadyFormatted = Component.text("Already processed");
            module.markFormatted(alreadyFormatted);

            // when
            Component result = module.formatComponent(alreadyFormatted, receiver);

            // then
            assertSame(alreadyFormatted, result);
            then(legacyConverter).should(never()).convert(any(), any());
        }

        @Test
        @DisplayName("should parse raw JSON only when allowed and recursively strip click, hover, and insertion events")
        void shouldParseRawJsonWhenAllowedAndStripInteractiveEventsRecursively() {
            // given
            Component malicious = Component.translatable(
                    "chat.type.text",
                    TranslationArgument.component(
                            Component.text("arg")
                                    .clickEvent(ClickEvent.runCommand("/op attacker"))
                                    .insertion("secret")
                    )
            ).clickEvent(ClickEvent.runCommand("/ban all"))
                    .hoverEvent(HoverEvent.showText(Component.text("bait")))
                    .insertion("root-insert")
                    .append(Component.text("child").clickEvent(ClickEvent.openUrl("https://evil.example")));

            String jsonPayload = GsonComponentSerializer.gson().serialize(malicious);
            Component rawTextWrapper = Component.text(jsonPayload);
            given(legacyConverter.convert(any(), eq(receiver))).willAnswer(inv -> inv.getArgument(0));

            // when
            // allowJson=true parses JSON and strips all interactive events recursively
            Component sanitized = module.formatComponent(rawTextWrapper, receiver, true);

            // then
            assertNotNull(sanitized);
            assertNull(sanitized.clickEvent());
            assertNull(sanitized.hoverEvent());
            assertNull(sanitized.insertion());

            TranslatableComponent translatable = (TranslatableComponent) sanitized;
            Component argComp = (Component) translatable.arguments().getFirst().value();
            assertNull(argComp.clickEvent());
            assertNull(argComp.insertion());

            Component childComp = sanitized.children().getFirst();
            assertNull(childComp.clickEvent());

            // when
            // allowJson=false (player chat) must never parse JSON payload
            Component unparsed = module.formatComponent(rawTextWrapper, receiver, false);

            // then
            assertSame(rawTextWrapper, unparsed);
            then(legacyConverter).should().convert(eq(rawTextWrapper), eq(receiver));
        }
    }

    @Nested
    @DisplayName("chat message and entity metadata formatting")
    class ChatAndEntityFormattingSpec {

        @Test
        @DisplayName("should route chat messages by type, respect config toggles, and update signed 1.19.3 fields")
        void shouldRouteChatMessagesByTypeAndUpdateSigned1193Fields() {
            // given
            Message.Format.Uniform.Types types = Message.Format.Uniform.Types.builder()
                    .actionBar(false)
                    .playerChat(true)
                    .systemChat(true)
                    .entityName(true)
                    .build();
            given(fileFacade.message().format().uniform().types()).willReturn(types);

            ChatMessage_v1_19_3 signedChat = mock(ChatMessage_v1_19_3.class);
            Component raw = Component.text("{\"text\":\"spoof\"}");
            Component converted = Component.text("converted");
            given(signedChat.getChatContent()).willReturn(raw);
            given(signedChat.getType()).willReturn(ChatTypes.CHAT);
            given(legacyConverter.convert(raw, receiver)).willReturn(converted);

            ChatMessage actionBar = mock(ChatMessage.class);
            given(actionBar.getChatContent()).willReturn(Component.text("bar"));
            given(actionBar.getType()).willReturn(ChatTypes.GAME_INFO);

            // when
            boolean signedFormatted = module.formatChatMessage(signedChat, receiver);
            boolean actionBarFormatted = module.formatChatMessage(actionBar, receiver);

            // then
            assertTrue(signedFormatted);
            then(signedChat).should().setPlainContent("converted");
            then(signedChat).should().setUnsignedChatContent(converted);
            assertFalse(actionBarFormatted);
        }

        @Test
        @DisplayName("should format entity metadata only when enabled while preserving non-text metadata")
        void shouldFormatEntityMetadataOnlyWhenEnabled() {
            // given
            given(fileFacade.message().format().uniform().types().entityName()).willReturn(false);
            Component original = Component.text("&aMob");
            Component formatted = Component.text("Mob");
            List<EntityData<?>> input = List.of(
                    new EntityData<>(2, EntityDataTypes.OPTIONAL_ADV_COMPONENT, Optional.of(original)),
                    new EntityData<>(3, EntityDataTypes.BOOLEAN, true)
            );

            // when
            // entityName disabled
            List<EntityData<?>> disabledResult = module.formatEntityMetadata(input, receiver);

            // then
            assertSame(input, disabledResult);

            // given
            // entityName enabled
            given(fileFacade.message().format().uniform().types().entityName()).willReturn(true);
            given(legacyConverter.convert(original, receiver)).willReturn(formatted);

            // when
            List<EntityData<?>> enabledResult = module.formatEntityMetadata(input, receiver);

            // then
            assertEquals(Optional.of(formatted), enabledResult.get(0).getValue());
            assertEquals(true, enabledResult.get(1).getValue());
        }
    }

    @Nested
    @DisplayName("scoreboard and team formatting")
    class ScoreboardFormattingSpec {

        @Test
        @DisplayName("should format fixed score formats and team info only when components actually change")
        void shouldFormatScoreFormatAndTeamInfoOnlyWhenChanged() {
            // given
            Component prefix = Component.text("&6[VIP] ");
            Component formattedPrefix = Component.text("[VIP] ");
            Component unchanged = Component.text("Team");

            given(legacyConverter.convert(prefix, receiver)).willReturn(formattedPrefix);
            given(legacyConverter.convert(unchanged, receiver)).willReturn(unchanged);

            ScoreFormat changedScore = new FixedScoreFormat(prefix);
            ScoreFormat unchangedScore = new FixedScoreFormat(unchanged);

            WrapperPlayServerTeams.ScoreBoardTeamInfo teamInfo = mock(WrapperPlayServerTeams.ScoreBoardTeamInfo.class);
            given(teamInfo.getDisplayName()).willReturn(unchanged);
            given(teamInfo.getPrefix()).willReturn(prefix);
            given(teamInfo.getSuffix()).willReturn(unchanged);

            // when
            ScoreFormat formattedScore = module.formatScoreFormat(changedScore, receiver);
            ScoreFormat keptScore = module.formatScoreFormat(unchangedScore, receiver);
            boolean teamModified = module.formatTeamInfo(teamInfo, receiver);

            // then
            assertEquals(formattedPrefix, ((FixedScoreFormat) formattedScore).getValue());
            assertSame(unchangedScore, keptScore);
            assertTrue(teamModified);
            then(teamInfo).should().setPrefix(formattedPrefix);
            then(teamInfo).should(never()).setDisplayName(any());
            then(teamInfo).should(never()).setSuffix(any());
        }
    }
}
