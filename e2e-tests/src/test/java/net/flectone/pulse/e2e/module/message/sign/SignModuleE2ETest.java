package net.flectone.pulse.e2e.module.message.sign;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.util.Vector3i;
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
@DisplayName("SignModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class SignModuleE2ETest {

    @Test
    @DisplayName("should notify staff via /spy when a player updates a formatted sign")
    void shouldSpyOnFormattedSignUpdates(TestServer server) {
        try (FlectonePulseTestSupport.ConfigSnapshot ignored = FlectonePulseTestSupport.snapshotConfigs(server, FlectonePulseTestSupport.MESSAGE_YML)) {
            // given
            FlectonePulseTestSupport.updateYamlValue(server, FlectonePulseTestSupport.MESSAGE_YML, "sign.enable", "true");
            FlectonePulseTestSupport.reloadFlectonePulse(server);

            MinecraftClient admin = (MinecraftClient) server.connectClient("SignAdmin", o -> o.locale("en_US"));
            MinecraftClient builder = (MinecraftClient) server.connectClient("SignBuilder", o -> o.locale("en_US"));
            server.nativeBridge().setOperator("SignAdmin", true);

            long spyOnMark = admin.mark();
            admin.sendCommand("/spy");
            admin.expectChat().since(spyOnMark).containsPlain("enabled spy mode").within(Duration.ofSeconds(5));

            // when
            long spySignMark = admin.mark();
            builder.updateSign(new Vector3i(0, 65, 0), "SecretSign", "Line2", "", "");

            // then
            admin.expectChat().since(spySignMark).containsPlain("SecretSign").within(Duration.ofSeconds(5));
        }
    }
}
