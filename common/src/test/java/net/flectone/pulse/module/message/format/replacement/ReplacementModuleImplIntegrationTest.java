package net.flectone.pulse.module.message.format.replacement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.config.setting.PermissionSetting;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.converter.ImagePixelConverter;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.MessageFormattingEvent;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.pipeline.MessagePipelineImpl;
import net.flectone.pulse.pipeline.MessagePipelineTestFixture;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.adapter.PlatformServerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.formatter.UrlFormatterImpl;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.serializer.ComponentSerializerImpl;
import net.flectone.pulse.service.SkinService;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ReplacementModuleImpl pipeline integration")
class ReplacementModuleImplIntegrationTest {

    private final ComponentSerializerImpl serializer = new ComponentSerializerImpl(new Gson());

    private PlatformPlayerAdapter playerAdapter;
    private ImagePixelConverter imageConverter;
    private MessagePipelineImpl pipeline;
    private ReplacementModuleImpl replacement;
    private FPlayer sender;
    private FPlayer receiver;

    @BeforeEach
    void setUp() {
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        PermissionChecker permissionChecker = mock(PermissionChecker.class);
        SocialService socialService = mock(SocialService.class);
        this.playerAdapter = mock(PlatformPlayerAdapter.class);
        this.imageConverter = mock(ImagePixelConverter.class);

        given(socialService.getSetting(any(), any(SettingText.class))).willReturn("en_us");
        given(permissionChecker.check(any(), (PermissionSetting) any())).willReturn(true);
        given(permissionChecker.check(any(), (PermissionSetting) isNull())).willReturn(true);
        given(fileFacade.permission().message().format().replacement().values()).willReturn(Map.of());

        Map<String, String> triggers = Map.of(
                "image", "https?://\\S+\\.(?:png|jpg)",
                "url", "https?://\\S+",
                "ping", "%ping%",
                "spoiler", "\\|\\|(.+?)\\|\\|",
                "command", "(?<!\\S)(/[a-zA-Z0-9_-]+)(?!\\S)",
                "bold", "\\*\\*(.+?)\\*\\*",
                "underline", "__(.+?)__"
        );
        given(fileFacade.message().format().replacement()).willReturn(new Message.Format.Replacement(true, triggers));

        Map<String, String> locValues = Map.of(
                "url", "<click:open_url:'<message_1>'><aqua><domain></aqua></click>",
                "image", "<hover:show_text:'<pixels>'><click:open_url:'<message_1>'><gold>[IMG:<domain>]</gold></click></hover>",
                "ping", "<green><value>ms</green>",
                "spoiler", "<hover:show_text:'<message_1>'><gray><symbols></gray></hover>",
                "command", "<click:run_command:'<raw_message_1>'>[<message_1>]</click>",
                "bold", "<b><message_1></b>",
                "underline", "<u><message_1></u>"
        );
        given(fileFacade.localization("en_us").message().format().replacement())
                .willReturn(new Localization.Message.Format.Replacement("█", locValues));

        ReplacementModuleImpl[] moduleHolder = new ReplacementModuleImpl[1];
        this.pipeline = MessagePipelineTestFixture.createPipeline(serializer, playerAdapter, event -> {
            if (event instanceof MessageFormattingEvent formattingEvent) {
                MessageContext ctx = formattingEvent.context();
                if (ctx.isFlag(MessageFlag.REPLACEMENT_MODULE)) {
                    ctx = moduleHolder[0].format(ctx);
                    ctx = moduleHolder[0].addTags(ctx);
                    return formattingEvent.withContext(ctx);
                }
            }

            return event;
        });

        this.replacement = new ReplacementModuleImpl(
                Caffeine.newBuilder().build(), Caffeine.newBuilder().build(), fileFacade, mock(ListenerRegistry.class), pipeline,
                mock(PlatformServerAdapter.class), playerAdapter, mock(SkinService.class), socialService,
                new UrlFormatterImpl(), permissionChecker, mock(ModuleController.class), serializer, imageConverter, mock(FLogger.class)
        );
        moduleHolder[0] = replacement;
        replacement.onEnable();

        this.sender = MessagePipelineTestFixture.mockPlayer("Alice", false, true);
        this.receiver = MessagePipelineTestFixture.mockPlayer("Bob", false, true);
    }

    @Test
    @DisplayName("should escape spoofed replacement tags inside player messages")
    void shouldEscapeSpoofedReplacementTagsInPlayerMessages() {
        // when
        Component spoofed = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("Try <replacement:\"ping\":\"hack\"> here")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        // then
        assertTrue(serializer.toPlain(spoofed).contains("<replacement:\"ping\":\"hack\">"));
    }

    @Test
    @DisplayName("should preserve ampersand query parameters in formatted URL OPEN_URL click events")
    void shouldPreserveAmpersandQueryParamsInFormattedUrls() {
        // when
        Component urlRendered = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("Check https://example.com/search?a=1&b=2 now")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.URL_PROCESSING, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        // then
        assertEquals("Check example.com now", serializer.toPlain(urlRendered));
        ClickEvent<?> urlClick = MessagePipelineTestFixture.findFirstClickEvent(urlRendered);
        assertNotNull(urlClick);
        assertEquals(ClickEvent.Action.OPEN_URL, urlClick.action());
        assertEquals("https://example.com/search?a=1&b=2", ((ClickEvent.Payload.Text) urlClick.payload()).value());
    }

    @Test
    @DisplayName("should convert image URLs and cache pixel rendering across repeated builds")
    void shouldConvertAndCacheImageUrls() {
        // given
        given(imageConverter.convert("https://cdn.example.com/cat.png")).willReturn(List.of("<red>##", "<blue>##"));
        MessageContext imgCtx = MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("Pic https://cdn.example.com/cat.png")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.URL_PROCESSING, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build();

        // when
        String firstImg = serializer.toPlain(pipeline.build(imgCtx));
        String secondImg = serializer.toPlain(pipeline.build(imgCtx));

        // then
        assertEquals("Pic [IMG:cdn.example.com]", firstImg);
        assertEquals("Pic [IMG:cdn.example.com]", secondImg);
        then(imageConverter).should(times(1)).convert("https://cdn.example.com/cat.png");
    }

    @Test
    @DisplayName("should resolve direct 1-arg tags, spoilers, and %ping% placeholders")
    void shouldResolveDirectOneArgTagsSpoilersAndPing() {
        // given
        given(playerAdapter.getPing(sender)).willReturn(42);

        // when
        MessageContext directOneArg = replacement.addTags(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("<replacement:url:'https://flectone.net/docs'>")
                .flag(MessageFlag.REPLACEMENT_MODULE, false)
                .flag(MessageFlag.URL_PROCESSING, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());
        Component spoilerRendered = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("Secret ||hello|| end")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());
        Component pingRendered = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("Ping: %ping%")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        // then
        assertEquals("flectone.net", serializer.toPlain(pipeline.build(directOneArg)));
        assertEquals("Secret █████ end", serializer.toPlain(spoilerRendered));
        assertEquals("Ping: 42ms", serializer.toPlain(pingRendered));
    }

    @Test
    @DisplayName("should resolve custom click replacements without recursion while preserving nested replacements")
    void shouldResolveCustomClickReplacementsWithoutRecursion() {
        // when
        Component commandRendered = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("Use /kit or /spawn")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());
        Component nestedMarkdown = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("**__nested__**")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        given(playerAdapter.supportsCustomClick(receiver.uuid())).willReturn(true);
        Component customClickRendered = pipeline.build(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message("Use /spawn")
                .flag(MessageFlag.PLAYER_MESSAGE, true)
                .flag(MessageFlag.REPLACEMENT_MODULE, true)
                .flag(MessageFlag.USE_CACHE, false)
                .build());

        // then
        assertEquals("Use [/kit] or [/spawn]", serializer.toPlain(commandRendered));
        ClickEvent<?> commandClick = MessagePipelineTestFixture.findFirstClickEvent(commandRendered);
        assertNotNull(commandClick);
        assertEquals(ClickEvent.Action.RUN_COMMAND, commandClick.action());
        assertEquals("/kit", ((ClickEvent.Payload.Text) commandClick.payload()).value());

        assertEquals("nested", serializer.toPlain(nestedMarkdown));

        ClickEvent<?> customClick = MessagePipelineTestFixture.findFirstClickEvent(customClickRendered);
        assertNotNull(customClick);
        assertEquals(ClickEvent.Action.CUSTOM, customClick.action());
        assertEquals("{command:\"/spawn\"}", ((ClickEvent.Payload.Custom) customClick.payload()).nbt().string());
    }
}
