package net.flectone.pulse.e2e.module.command.chatcolor;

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
@DisplayName("ChatcolorModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class ChatcolorModuleE2ETest {

    @Test
    @DisplayName("should isolate per-player /chatcolor see preferences across receivers")
    void shouldIsolatePerPlayerChatColorPreferences(TestServer server) {
        // given
        MinecraftClient colorAlice = (MinecraftClient) server.connectClient("ColAlice");
        MinecraftClient colorBob = (MinecraftClient) server.connectClient("ColBob");
        MinecraftClient speaker = (MinecraftClient) server.connectClient("ColSpeaker");

        server.nativeBridge().setOperator("ColAlice", true);
        double y = speaker.y();
        server.nativeBridge().teleportPlayer("ColAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("ColBob", null, 6, y, 0);
        server.nativeBridge().teleportPlayer("ColSpeaker", null, 10, y, 0);

        long setMark = colorAlice.mark();
        colorAlice.sendCommand("/chatcolor see #11ee99");
        colorAlice.expectChat().since(setMark).containsPlain("Your colors:").within(Duration.ofSeconds(5));

        // when
        long aliceMark = colorAlice.mark();
        long bobMark = colorBob.mark();
        speaker.sendChat("CheckPersonalColorIsolation");

        // then
        ChatMessage aliceMsg = colorAlice.expectChat()
                .since(aliceMark)
                .containsPlain("CheckPersonalColorIsolation")
                .hasHexColor("#11ee99")
                .within(Duration.ofSeconds(5));
        ChatMessage bobMsg = colorBob.expectChat()
                .since(bobMark)
                .containsPlain("CheckPersonalColorIsolation")
                .within(Duration.ofSeconds(5));

        assertTrue(ComponentAssertions.hasHexColor(aliceMsg.component(), "#11ee99"));
        assertFalse(
                ComponentAssertions.hasHexColor(bobMsg.component(), "#11ee99"),
                "ColBob must NOT inherit ColAlice's personal 'see' chat color"
        );
    }
}
