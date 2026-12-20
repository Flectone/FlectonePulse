package net.flectone.pulse.module.message.format.moderation.caps;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import net.flectone.pulse.config.Permission;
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

@DisplayName("CapsModuleImpl")
class CapsModuleImplTest {

    @Test
    @DisplayName("should enforce strict > ratio, ignore non-letters, count violation once for sender, and respect bypass")
    void shouldEnforceRatioCountViolationOnceAndRespectBypass() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        PermissionChecker permissionChecker = mock(PermissionChecker.class);
        ModerationService moderationService = mock(ModerationService.class);
        Message.Format.Moderation.Caps config = new Message.Format.Moderation.Caps(true, 3, 60L, 0.7);
        Permission.PermissionEntry bypassPerm = mock(Permission.PermissionEntry.class);

        given(fileFacade.message().format().moderation().caps()).willReturn(config);
        given(fileFacade.permission().message().format().moderation().caps().bypass()).willReturn(bypassPerm);

        CapsModuleImpl module = new CapsModuleImpl(
                fileFacade, permissionChecker, mock(ListenerRegistry.class),
                mock(ModuleController.class), moderationService, mock(SocialService.class)
        );
        FPlayer alice = player("Alice");
        FPlayer bob = player("Bob");

        // when
        // exact boundary 7/10 = 0.7
        MessageContext exactBoundary = module.format(context(alice, alice, "ABCDEFGhij"));

        // then
        assertEquals("ABCDEFGhij", exactBoundary.message());
        then(moderationService).should(never()).addViolation(any(), any(), any());

        // when
        // above boundary 8/10 > 0.7, broadcast to bob, and non-letters only
        MessageContext overBoundary = module.format(context(alice, alice, "ABCDEFGHij"));
        MessageContext toOther = module.format(context(alice, bob, "ПРИВЕТ ВСЕМ!"));
        MessageContext nonLetters = module.format(context(alice, alice, "123456!!!😀"));

        // then
        assertEquals("abcdefghij", overBoundary.message());
        assertFalse(overBoundary.isFlag(MessageFlag.USE_CACHE));
        assertEquals("привет всем!", toOther.message());
        assertEquals("123456!!!😀", nonLetters.message());
        then(moderationService).should(times(1)).addViolation(alice.uuid(), module, config);

        // given
        // bypass permission granted
        given(permissionChecker.check(alice, bypassPerm)).willReturn(true);

        // when
        MessageContext bypassed = module.format(context(alice, alice, "ADMIN SCREAM"));

        // then
        assertEquals("ADMIN SCREAM", bypassed.message());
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
