package net.flectone.pulse.module.message.format.moderation.delete;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import com.google.gson.Gson;
import java.util.List;
import java.util.UUID;
import net.flectone.pulse.config.Localization;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.constant.SettingText;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.pipeline.MessagePipelineImpl;
import net.flectone.pulse.pipeline.MessagePipelineTestFixture;
import net.flectone.pulse.platform.adapter.PlatformPlayerAdapter;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.platform.sender.MessageSender;
import net.flectone.pulse.serializer.ComponentSerializerImpl;
import net.flectone.pulse.service.FPlayerService;
import net.flectone.pulse.service.SocialService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

@DisplayName("DeleteModuleImpl pipeline integration")
class DeleteModuleImplIntegrationTest {

    private final ComponentSerializerImpl serializer = new ComponentSerializerImpl(new Gson());

    private FileFacade fileFacade;
    private MessageSender messageSender;
    private MessagePipelineImpl pipeline;
    private DeleteModuleImpl deleteModule;
    private FPlayer alice;
    private FPlayer offline;

    @BeforeEach
    void setUp() {
        this.fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        FPlayerService fPlayerService = mock(FPlayerService.class);
        this.messageSender = mock(MessageSender.class);
        SocialService socialService = mock(SocialService.class);
        PlatformPlayerAdapter playerAdapter = mock(PlatformPlayerAdapter.class);

        given(socialService.getSetting(any(), any(SettingText.class))).willReturn("en_us");
        given(fileFacade.message().format().moderation().delete()).willReturn(new Message.Format.Moderation.Delete(true, 3));
        given(fileFacade.localization("en_us").message().format().moderation().delete())
                .willReturn(new Localization.Message.Format.Moderation.Delete(
                        "<click:run_command:'/deletemsg <uuid>'><red>[X]</red></click>",
                        "<gray>[deleted]</gray>"
                ));

        this.pipeline = MessagePipelineTestFixture.createPipeline(serializer, playerAdapter, event -> event);
        this.deleteModule = new DeleteModuleImpl(
                fileFacade, mock(ListenerRegistry.class), pipeline, fPlayerService,
                messageSender, mock(ModuleController.class), socialService
        );

        this.alice = MessagePipelineTestFixture.mockPlayer("Alice", false, true);
        this.offline = MessagePipelineTestFixture.mockPlayer("Offline", false, false);
        given(fPlayerService.getFPlayer(alice.uuid())).willReturn(alice);
    }

    @Test
    @DisplayName("should render clickable delete tag with message UUID")
    void shouldRenderClickableDeleteTag() {
        // given
        UUID messageUuid = UUID.randomUUID();
        MessageContext withDeleteTag = deleteModule.addTag(MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(alice)
                .receiver(alice)
                .message("<delete> Hello!")
                .flag(MessageFlag.USE_CACHE, false)
                .build(), messageUuid);

        // when
        Component rendered = pipeline.build(withDeleteTag);

        // then
        assertEquals("[X] Hello!", serializer.toPlain(rendered));
        ClickEvent<?> deleteClick = MessagePipelineTestFixture.findFirstClickEvent(rendered);
        assertNotNull(deleteClick);
        assertEquals("/deletemsg " + messageUuid, ((ClickEvent.Payload.Text) deleteClick.payload()).value());
    }

    @Test
    @DisplayName("should ignore offline players, track cache, and evict oldest entries FIFO beyond history length")
    void shouldEnforceFifoHistoryAndIgnoreOfflinePlayers() {
        // given
        UUID msg1 = UUID.randomUUID();
        UUID msg2 = UUID.randomUUID();
        UUID msg3 = UUID.randomUUID();
        UUID msg4 = UUID.randomUUID();
        Component comp2 = Component.text("m2");

        // when
        deleteModule.save(offline, msg1, Component.text("ignored"), true);
        deleteModule.save(alice, msg1, Component.text("m1"), true);
        deleteModule.save(alice, msg2, comp2, true);
        deleteModule.save(alice, msg3, Component.text("m3"), true);
        deleteModule.save(alice, msg4, Component.text("m4"), true);

        // then
        assertFalse(deleteModule.isCached(offline, Component.text("ignored")));
        assertTrue(deleteModule.isCached(alice, comp2));
        deleteModule.removeCache(alice, comp2);
        assertFalse(deleteModule.isCached(alice, comp2));
        assertFalse(deleteModule.remove(alice, msg1));
    }

    @Test
    @DisplayName("should replay chat with placeholder format or drop line and pad newline when blank")
    void shouldReplayUpdatedChatOnRemovalForPlaceholderAndBlankFormats() {
        // given
        UUID msg2 = UUID.randomUUID();
        UUID msg3 = UUID.randomUUID();
        UUID msg4 = UUID.randomUUID();
        deleteModule.save(alice, msg2, Component.text("m2"), true);
        deleteModule.save(alice, msg3, Component.text("m3"), true);
        deleteModule.save(alice, msg4, Component.text("m4"), true);

        // when
        // remove msg2 with placeholder format
        boolean removedMsg2 = deleteModule.remove(alice, msg2);

        // then
        assertTrue(removedMsg2);
        ArgumentCaptor<Component> sentCaptor = ArgumentCaptor.forClass(Component.class);
        then(messageSender).should(times(3)).sendMessage(eq(alice), sentCaptor.capture(), eq(true));
        assertEquals(List.of("[deleted]", "m3", "m4"), sentCaptor.getAllValues().stream().map(serializer::toPlain).toList());

        // given
        // blank delete format
        given(fileFacade.localization("en_us").message().format().moderation().delete())
                .willReturn(new Localization.Message.Format.Moderation.Delete("[X]", ""));

        // when
        // remove msg3
        boolean removedMsg3 = deleteModule.remove(alice, msg3);

        // then
        assertTrue(removedMsg3);
        ArgumentCaptor<Component> blankReplayCaptor = ArgumentCaptor.forClass(Component.class);
        then(messageSender).should(times(6)).sendMessage(eq(alice), blankReplayCaptor.capture(), eq(true));
        List<String> secondReplay = blankReplayCaptor.getAllValues().subList(3, 6).stream().map(serializer::toPlain).toList();
        assertEquals(List.of("\n", "[deleted]", "m4"), secondReplay);
    }
}
