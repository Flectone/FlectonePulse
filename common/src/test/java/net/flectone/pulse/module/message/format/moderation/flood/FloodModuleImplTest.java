package net.flectone.pulse.module.message.format.moderation.flood;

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

@DisplayName("FloodModuleImpl")
class FloodModuleImplTest {

    @Test
    @DisplayName("should trim repeated symbols and words across both trim modes case-insensitively")
    void shouldTrimRepeatedSymbolsAndWordsAcrossBothModes() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        ModerationService moderationService = mock(ModerationService.class);
        Message.Format.Moderation.Flood capConfig = new Message.Format.Moderation.Flood(true, false, 3, 60L, 3, 2);
        given(fileFacade.message().format().moderation().flood()).willReturn(capConfig);

        FloodModuleImpl module = new FloodModuleImpl(
                fileFacade, mock(PermissionChecker.class), mock(ListenerRegistry.class),
                mock(ModuleController.class), moderationService, mock(SocialService.class)
        );
        FPlayer alice = player("Alice");

        // when
        // exact limits
        MessageContext withinLimit = module.format(context(alice, "heeey hi hi"));

        // then
        assertEquals("heeey hi hi", withinLimit.message());
        then(moderationService).should(never()).addViolation(any(), any(), any());

        // when
        // exceeding limits with trimToSingle=false
        MessageContext capped = module.format(context(alice, "heeeeeey приииивет hi HI Hi hi"));

        // then
        assertEquals("heeey прииивет hi hi", capped.message());
        assertFalse(capped.isFlag(MessageFlag.USE_CACHE));
        then(moderationService).should(times(1)).addViolation(alice.uuid(), module, capConfig);

        // given
        // trimToSingle=true
        Message.Format.Moderation.Flood singleConfig = new Message.Format.Moderation.Flood(true, true, 3, 60L, 2, 2);
        given(fileFacade.message().format().moderation().flood()).willReturn(singleConfig);

        // when
        MessageContext collapsed = module.format(context(alice, "heeeey ok OK ok"));

        // then
        assertEquals("hey ok", collapsed.message());
    }

    private static FPlayer player(String name) {
        FPlayer player = mock(FPlayer.class);
        given(player.uuid()).willReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        given(player.name()).willReturn(name);
        return player;
    }

    private static MessageContext context(FPlayer player, String message) {
        return MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message(message)
                .flag(MessageFlag.VIOLATION_PROCESSING, true)
                .flag(MessageFlag.USE_CACHE, true)
                .build();
    }
}
