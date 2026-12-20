package net.flectone.pulse.e2e.module.message.brand;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.state.PluginMessageState;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("BrandModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class BrandModuleE2ETest {

    @Test
    @DisplayName("should send custom brand plugin message from BrandModule")
    void shouldSendCustomBrandPluginMessage(TestServer server) {
        // when
        MinecraftClient player = (MinecraftClient) server.connectClient("BrandPlayer", o -> o.locale("en_US"));

        // then
        PluginMessageState.PluginPayload brand = player.pluginMessages().awaitMessage("minecraft:brand", Duration.ofSeconds(8));
        assertTrue(brand.dataAsUtf8().contains("Minecraft"));
    }
}
