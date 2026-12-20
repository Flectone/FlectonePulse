package net.flectone.pulse.e2e.module.command.afk;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("AfkModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class AfkModuleE2ETest {

    @Test
    @DisplayName("should add AFK icon to TabList on /afk and clear it automatically on player movement")
    void shouldToggleAfkIconInTabListAndClearOnMovement(TestServer server) {
        // given
        MinecraftClient player = (MinecraftClient) server.connectClient("AfkPlayer", o -> o.locale("en_us"));
        MinecraftClient observer = (MinecraftClient) server.connectClient("AfkObserver", o -> o.locale("en_us"));

        player.expectChat().containsPlain("AfkPlayer").within(Duration.ofSeconds(5));
        observer.expectChat().containsPlain("AfkObserver").within(Duration.ofSeconds(5));

        // when & then
        // /afk adds ⌚ in TabList
        long afkMark = observer.mark();
        player.sendCommand("/afk");
        observer.expectChat().since(afkMark).containsPlain("AfkPlayer").within(Duration.ofSeconds(5));
        observer.tabList().awaitEntry(
                "AfkPlayer",
                entry -> entry.displayNamePlain().contains("⌚"),
                Duration.ofSeconds(8)
        );

        // when & then
        // walking smoothly exits AFK and clears ⌚
        long backMark = observer.mark();
        double startX = player.x();
        double startY = player.y();
        double startZ = player.z();
        for (int step = 1; step <= 4; step++) {
            player.moveTo(startX + step * 0.6, startY, startZ);
            FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(100));
        }

        observer.expectChat().since(backMark).containsPlain("AfkPlayer").within(Duration.ofSeconds(8));
        observer.tabList().awaitEntry(
                "AfkPlayer",
                entry -> !entry.displayNamePlain().contains("⌚"),
                Duration.ofSeconds(8)
        );
    }
}
