package net.flectone.pulse.e2e.module.message.serverlink;

import static org.junit.jupiter.api.Assertions.assertFalse;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import java.util.List;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.state.ServerLinksState;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("ServerlinkModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class ServerlinkModuleE2ETest {

    @Test
    @DisplayName("should push Minecraft 1.21+ SERVER_LINKS packet when serverlink module is enabled")
    void shouldPushServerLinksPacket(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "serverlink.enable", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "serverlink.ticker.period", "20");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            // when
            MinecraftClient player = (MinecraftClient) server.connectClient("LinkPlayer");

            // then
            List<ServerLinksState.ServerLinkEntry> links = player.serverLinks().awaitLinks(
                    entries -> entries.stream().anyMatch(entry -> entry.url().contains("flectone.net")),
                    Duration.ofSeconds(10)
            );
            assertFalse(links.isEmpty());
        }
    }
}
