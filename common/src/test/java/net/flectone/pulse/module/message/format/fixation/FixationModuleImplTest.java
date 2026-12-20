package net.flectone.pulse.module.message.format.fixation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

import java.util.List;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("FixationModuleImpl")
class FixationModuleImplTest {

    @Test
    @DisplayName("should capitalize Latin and Cyrillic text, append end dot, and respect non-dot symbols and disabled state")
    void shouldCapitalizeAddEndDotAndRespectNonDotSymbols() {
        // given
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        ModuleController moduleController = mock(ModuleController.class);
        given(fileFacade.message().format().fixation()).willReturn(
                new Message.Format.Fixation(true, true, true, List.of(".", "!", "?", ","))
        );

        FixationModuleImpl module = new FixationModuleImpl(fileFacade, mock(ListenerRegistry.class), moduleController);
        FPlayer player = mock(FPlayer.class);

        // when & then
        assertEquals("Hello world.", module.format(baseContext(player, "hello world")).message());
        assertEquals("Привет мир.", module.format(baseContext(player, "привет мир")).message());
        assertEquals("Already ended?", module.format(baseContext(player, "already ended?")).message());
        assertEquals("Excited!", module.format(baseContext(player, "excited!")).message());
        assertEquals("   ", module.format(baseContext(player, "   ")).message());

        // given
        // module disabled for player
        given(moduleController.isDisabledFor(module, player)).willReturn(true);

        // when & then
        assertEquals("disabled", module.format(baseContext(player, "disabled")).message());
    }

    private static MessageContext baseContext(FPlayer player, String message) {
        return MessageContext.builder()
                .module(ModuleName.MESSAGE_CHAT)
                .sender(player)
                .receiver(player)
                .message(message)
                .build();
    }
}
