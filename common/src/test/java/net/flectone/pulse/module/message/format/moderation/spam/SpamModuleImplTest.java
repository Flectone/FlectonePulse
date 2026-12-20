package net.flectone.pulse.module.message.format.moderation.spam;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.util.UUID;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.service.ModerationService;
import net.flectone.pulse.service.SocialService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SpamModuleImpl")
class SpamModuleImplTest {

    @Test
    @DisplayName("should enforce same-message vs any-message interval and clear state on removeMessage and onDisable")
    void shouldEnforceSameAndAnyMessageIntervalsAndClearState() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        ModerationService moderationService = mock(ModerationService.class);
        Message.Format.Moderation.Spam sameOnly = new Message.Format.Moderation.Spam(true, true, 3, 60L, 100L);
        given(fileFacade.message().format().moderation().spam()).willReturn(sameOnly);

        SpamModuleImpl module = new SpamModuleImpl(
                fileFacade, mock(PermissionChecker.class), mock(ListenerRegistry.class),
                mock(ModuleController.class), moderationService, mock(SocialService.class)
        );
        FPlayer alice = player("Alice");
        FPlayer bob = player("Bob");

        // when
        // first message and a different message with sameMessage=true
        MessageContext first = module.format(context(alice, alice, "hello"));
        module.format(context(alice, alice, "different"));

        // then
        assertFalse(first.isFlag(MessageFlag.USE_CACHE));
        then(moderationService).should(never()).addViolation(any(), any(), any());

        // when
        // case-insensitive duplicate within interval and broadcast to bob
        module.format(context(alice, alice, "DIFFERENT"));
        module.format(context(alice, bob, "DIFFERENT"));

        // then
        // violation counted exactly once
        then(moderationService).should(times(1)).addViolation(alice.uuid(), module, sameOnly);

        // when
        // removeMessage resets player history
        module.removeMessage(alice);
        module.format(context(alice, alice, "DIFFERENT"));

        // then
        // no new violation
        then(moderationService).should(times(1)).addViolation(alice.uuid(), module, sameOnly);

        // given
        // sameMessage=false triggers even on different text
        Message.Format.Moderation.Spam anyFast = new Message.Format.Moderation.Spam(true, false, 3, 60L, 100L);
        given(fileFacade.message().format().moderation().spam()).willReturn(anyFast);

        // when
        module.format(context(alice, alice, "totally new text"));

        // then
        then(moderationService).should(times(1)).addViolation(alice.uuid(), module, anyFast);

        // when
        // onDisable clears all tracked messages
        module.onDisable();
        module.format(context(alice, alice, "totally new text"));

        // then
        // no additional violation
        then(moderationService).should(times(1)).addViolation(alice.uuid(), module, anyFast);
    }

    private static FPlayer player(String name) {
        FPlayer player = mock(FPlayer.class);
        given(player.uuid()).willReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        given(player.name()).willReturn(name);
        return player;
    }

    private static MessageContext context(FPlayer sender, FPlayer receiver, String message) {
        return MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(sender)
                .receiver(receiver)
                .message(message)
                .flag(MessageFlag.VIOLATION_PROCESSING, true)
                .flag(MessageFlag.USE_CACHE, true)
                .build();
    }
}
