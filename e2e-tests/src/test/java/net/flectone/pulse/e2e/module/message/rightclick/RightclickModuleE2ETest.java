package net.flectone.pulse.e2e.module.message.rightclick;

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
@DisplayName("RightclickModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class RightclickModuleE2ETest {

    @Test
    @DisplayName("should show target player name in actionbar on right-click interaction")
    void shouldShowPlayerInfoActionBarOnRightClick(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("RcAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("RcBob", o -> o.locale("en_US"));

        double y = alice.y();
        server.nativeBridge().teleportPlayer("RcAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("RcBob", null, 4, y, 0);

        // when
        long rightClickMark = bob.mark();
        bob.interactEntity(alice.entityId(), false);

        // then
        bob.expectActionBar().since(rightClickMark).containsPlain("RcAlice").within(Duration.ofSeconds(5));
    }
}
