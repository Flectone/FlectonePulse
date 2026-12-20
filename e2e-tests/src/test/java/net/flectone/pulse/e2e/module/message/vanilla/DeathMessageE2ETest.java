package net.flectone.pulse.e2e.module.message.vanilla;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import java.util.regex.Pattern;
import net.flectone.debugstick.common.ChatMessage;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("VanillaModule death messages")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class DeathMessageE2ETest {

    private static final Pattern CYRILLIC_PATTERN = Pattern.compile("[\\u0400-\\u04FF]");

    @Test
    @DisplayName("should render per-player localized death messages on real player kill")
    void shouldRenderPerPlayerLocalizedDeathMessagesOnKill(TestServer server) {
        // given
        MinecraftClient victim = (MinecraftClient) server.connectClient("DeathVictim", o -> o.locale("en_us"));
        MinecraftClient ruWatcher = (MinecraftClient) server.connectClient("DeathRuWatch", o -> o.locale("ru_ru"));

        victim.expectChat().containsPlain("DeathVictim").within(Duration.ofSeconds(5));
        ruWatcher.expectChat().containsPlain("DeathRuWatch").within(Duration.ofSeconds(5));

        victim.updateLocale("en_us");
        ruWatcher.updateLocale("ru_ru");
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(400));

        // when
        long victimMark = victim.mark();
        long ruMark = ruWatcher.mark();
        server.nativeBridge().killPlayer("DeathVictim");

        // then
        ChatMessage enDeath = victim.expectChat()
                .since(victimMark)
                .containsPlain("DeathVictim")
                .within(Duration.ofSeconds(6));
        ChatMessage ruDeath = ruWatcher.expectChat()
                .since(ruMark)
                .containsPlain("DeathVictim")
                .within(Duration.ofSeconds(6));

        assertTrue(
                CYRILLIC_PATTERN.matcher(ruDeath.plainText()).find(),
                "Russian watcher should receive localized Cyrillic death message, got: " + ruDeath.plainText()
        );
        assertFalse(
                CYRILLIC_PATTERN.matcher(enDeath.plainText()).find(),
                "English victim should receive English death message (no Cyrillic), got: " + enDeath.plainText()
        );
    }
}
