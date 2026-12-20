package net.flectone.pulse.e2e.module.message.greeting;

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
@DisplayName("GreetingModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class GreetingModuleE2ETest {

    @Test
    @DisplayName("should deliver formatted join greeting when greeting module is enabled")
    void shouldDeliverGreetingOnJoin(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "greeting.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            // when
            MinecraftClient player = (MinecraftClient) server.connectClient("GreetPlayer");

            // then
            player.expectChat()
                    .containsPlain("Hello,")
                    .containsPlain("GreetPlayer")
                    .within(Duration.ofSeconds(10));
        }
    }
}
