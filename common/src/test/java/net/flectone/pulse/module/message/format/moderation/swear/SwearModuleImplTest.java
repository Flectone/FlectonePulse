package net.flectone.pulse.module.message.format.moderation.swear;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.List;
import java.util.UUID;
import net.flectone.pulse.checker.PermissionChecker;
import net.flectone.pulse.config.Message;
import net.flectone.pulse.constant.MessageFlag;
import net.flectone.pulse.constant.ModuleName;
import net.flectone.pulse.file.FileFacade;
import net.flectone.pulse.logging.FLogger;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.model.event.message.context.MessageContext;
import net.flectone.pulse.pipeline.MessagePipeline;
import net.flectone.pulse.platform.controller.ModuleController;
import net.flectone.pulse.platform.registry.ListenerRegistry;
import net.flectone.pulse.service.ModerationService;
import net.flectone.pulse.service.SocialService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SwearModuleImpl")
class SwearModuleImplTest {

    @Test
    @DisplayName("should handle invalid regex safely, protect ignored full words, strip quotes, and clear cache on disable")
    void shouldHandleInvalidRegexProtectIgnoredWordsAndClearCache() {
        // given
        Cache<String, String> cache = Caffeine.newBuilder().build();
        FileFacade fileFacade = mock(FileFacade.class, RETURNS_DEEP_STUBS);
        FLogger fLogger = mock(FLogger.class);
        ModerationService moderationService = mock(ModerationService.class);

        SwearModuleImpl module = new SwearModuleImpl(
                cache, fileFacade, fLogger, mock(ListenerRegistry.class), mock(PermissionChecker.class),
                mock(MessagePipeline.class), mock(ModuleController.class), moderationService, mock(SocialService.class)
        );
        FPlayer alice = player("Alice");

        // given
        // invalid regex in config
        given(fileFacade.message().format().moderation().swear()).willReturn(
                new Message.Format.Moderation.Swear(true, 3, 60L, List.of(), List.of("[unclosed_regex"))
        );

        // when
        module.onEnable();

        // then
        assertNull(module.getCombinedPattern());
        then(fLogger).should().warning(any(Throwable.class));

        // given
        // valid regex and ignore list for false-positive protection
        Message.Format.Moderation.Swear validConfig = new Message.Format.Moderation.Swear(
                true, 3, 60L,
                List.of("тебе", "scunthorpe"),
                List.of("(?i)еб", "(?i)cunt", "(?i)bad'word")
        );
        given(fileFacade.message().format().moderation().swear()).willReturn(validConfig);
        module.onEnable();

        // when
        // ignored enclosing words
        MessageContext safeText = module.format(context(alice, "привет тебе из scunthorpe"));

        // then
        assertEquals("привет тебе из scunthorpe", safeText.message());
        then(moderationService).should(never()).addViolation(any(), any(), any());

        // when
        // real swear match containing single quote
        MessageContext censored = module.format(context(alice, "say bad'word now"));

        // then
        assertEquals("say <swear:'badword'> now", censored.message());
        assertFalse(censored.isFlag(MessageFlag.USE_CACHE));
        then(moderationService).should(times(1)).addViolation(alice.uuid(), module, validConfig);
        assertTrue(cache.estimatedSize() > 0);

        // when
        module.onDisable();

        // then
        assertEquals(0, cache.asMap().size());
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
