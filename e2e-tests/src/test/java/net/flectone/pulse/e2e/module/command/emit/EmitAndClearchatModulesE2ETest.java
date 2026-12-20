package net.flectone.pulse.e2e.module.command.emit;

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
@DisplayName("EmitModule and ClearchatModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class EmitAndClearchatModulesE2ETest {

    @Test
    @DisplayName("should deliver BossBar and Title packets via /emit")
    void shouldDeliverBossBarAndTitleViaEmitCommand(TestServer server) {
        // given
        MinecraftClient admin = (MinecraftClient) server.connectClient("EmitAdmin");
        admin.expectChat().containsPlain("EmitAdmin").within(Duration.ofSeconds(5));
        server.nativeBridge().setOperator("EmitAdmin", true);

        // when & then
        admin.sendCommand("/emit EmitAdmin BOSS_BAR LivePulseBossBar");
        admin.bossBars().awaitBossBar(bar -> bar.titlePlain().contains("LivePulseBossBar"), Duration.ofSeconds(6));

        admin.sendCommand("/emit EmitAdmin TITLE LivePulseTitleBanner");
        admin.titles().awaitTitleContaining("LivePulseTitleBanner", Duration.ofSeconds(6));
    }

    @Test
    @DisplayName("should wipe chat cleanly without errors on /clearchat")
    void shouldWipeChatWithoutErrorsOnClearChat(TestServer server) {
        // given
        MinecraftClient admin = (MinecraftClient) server.connectClient("ClrAdmin");
        admin.expectChat().containsPlain("ClrAdmin").within(Duration.ofSeconds(5));
        server.nativeBridge().setOperator("ClrAdmin", true);

        // when
        long clearChatMark = admin.mark();
        admin.sendCommand("/clearchat");

        // then
        admin.expectChat().since(clearChatMark).within(Duration.ofSeconds(5));
    }
}
