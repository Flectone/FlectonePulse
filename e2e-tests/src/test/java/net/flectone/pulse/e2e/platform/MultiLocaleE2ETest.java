package net.flectone.pulse.e2e.platform;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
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
@DisplayName("Per-player multi-locale rendering")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class MultiLocaleE2ETest {

    @Test
    @DisplayName("should render Russian and English simultaneously and switch locale live via CLIENT_SETTINGS")
    void shouldRenderMultiLocaleSimultaneouslyAndSwitchLocaleLive(TestServer server) {
        // given
        MinecraftClient rus = (MinecraftClient) server.connectClient("LocRus", o -> o.locale("ru_ru"));
        MinecraftClient eng = (MinecraftClient) server.connectClient("LocEng", o -> o.locale("en_us"));
        long engConnectedAt = System.nanoTime();

        rus.expectChat().containsPlain("LocRus").within(Duration.ofSeconds(5));
        eng.expectChat().containsPlain("LocEng").within(Duration.ofSeconds(5));

        rus.updateLocale("ru_ru");
        eng.updateLocale("en_us");
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(500));

        double y = rus.y();
        server.nativeBridge().teleportPlayer("LocRus", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("LocEng", null, 5, y, 0);

        // when
        // both players observe /coin simultaneously
        long rusMark = rus.mark();
        long engMark = eng.mark();
        rus.sendCommand("/coin");

        // then
        ChatMessage rusCoin = rus.expectChat().since(rusMark).containsPlain("LocRus").within(Duration.ofSeconds(5));
        ChatMessage engCoin = eng.expectChat().since(engMark).containsPlain("LocRus").within(Duration.ofSeconds(5));

        assertTrue(containsCyrillic(rusCoin.plainText()), "ru_ru client should receive Cyrillic text, got: " + rusCoin.plainText());
        assertNotEquals(rusCoin.plainText(), engCoin.plainText(), "ru_ru and en_us clients should receive different translations");

        // when
        // English client switches locale live to ru_ru (after the 40-tick login CLIENT_SETTINGS task has settled)
        long elapsedMs = Duration.ofNanos(System.nanoTime() - engConnectedAt).toMillis();
        if (elapsedMs < 2500) {
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(2500 - elapsedMs));
        }
        eng.updateLocale("ru_ru");
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(500));
        long engSwitchedMark = eng.mark();
        eng.sendCommand("/coin");

        // then
        ChatMessage engAfterSwitch = eng.expectChat().since(engSwitchedMark).containsPlain("LocEng").within(Duration.ofSeconds(5));
        assertTrue(
                containsCyrillic(engAfterSwitch.plainText()),
                "After live CLIENT_SETTINGS locale switch to ru_ru, client should get Cyrillic text, got: " + engAfterSwitch.plainText()
        );
    }

    private static boolean containsCyrillic(String text) {
        return text.chars().anyMatch(ch -> ch >= 0x0400 && ch <= 0x04FF);
    }
}
