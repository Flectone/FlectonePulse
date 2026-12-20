package net.flectone.pulse.e2e.module.message.format.uniform;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import net.flectone.debugstick.common.ChatMessage;
import net.flectone.debugstick.common.ComponentAssertions;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("UniformModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class UniformModuleE2ETest {

    @Test
    @DisplayName("should intercept vanilla /tellraw and render MiniMessage hex when uniform system_chat is enabled")
    void shouldFormatVanillaTellrawWithUniformModule(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.uniform.enable", "true");
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "format.uniform.types.system_chat", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient player = (MinecraftClient) server.connectClient("UniPlayer");

            // when
            long uniformMark = player.mark();
            server.nativeBridge().executeConsoleCommand("tellraw UniPlayer {\"text\":\"<color:#ff3399>UniformHexText</color>\"}");

            // then
            ChatMessage uniformMsg = player.expectChat()
                    .since(uniformMark)
                    .containsPlain("UniformHexText")
                    .hasHexColor("#ff3399")
                    .within(Duration.ofSeconds(6));
            assertTrue(ComponentAssertions.hasHexColor(uniformMsg.component(), "#ff3399"));
            assertFalse(uniformMsg.plainText().contains("<color:"));
        }
    }
}
