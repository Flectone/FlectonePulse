package net.flectone.pulse.e2e.module.command.ban;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import java.util.List;
import net.flectone.debugstick.common.ChatMessage;
import net.flectone.debugstick.common.ComponentAssertions;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("BanModule, BanlistModule, and KickModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class BanAndKickModulesE2ETest {

    @Test
    @DisplayName("should reject banned player at login with custom reason and allow reconnect after /unban")
    void shouldRejectBannedPlayerAtLoginAndAllowReconnectAfterUnban(TestServer server) {
        // given
        MinecraftClient target = (MinecraftClient) server.connectClient("BanTarget", o -> o.locale("en_US"));
        target.expectChat().containsPlain("BanTarget").within(Duration.ofSeconds(5));
        target.disconnect();

        // when
        long banLogMark = server.logWatcher().markLogs();
        server.nativeBridge().executeConsoleCommand("ban BanTarget 1h PulseBanReason");
        server.logWatcher().awaitLogSince(
                banLogMark,
                line -> {
                    String plain = FlectonePulseTestSupport.stripAnsi(line);
                    return plain.contains("BanTarget") && plain.contains("has banned");
                },
                Duration.ofSeconds(5),
                "ban BanTarget"
        );
        Component disconnectReason = server.connectExpectingDisconnect("BanTarget");

        // then
        assertTrue(
                ComponentAssertions.plainText(disconnectReason).contains("PulseBanReason")
                        || ComponentAssertions.toJson(disconnectReason).contains("PulseBanReason"),
                "Ban disconnect must include custom reason, got: " + ComponentAssertions.toJson(disconnectReason)
        );

        // when & then
        long unbanLogMark = server.logWatcher().markLogs();
        server.nativeBridge().executeConsoleCommand("unban BanTarget");
        server.logWatcher().awaitLogSince(
                unbanLogMark,
                line -> {
                    String plain = FlectonePulseTestSupport.stripAnsi(line);
                    return plain.contains("BanTarget") && plain.contains("unbanned");
                },
                Duration.ofSeconds(5),
                "unban BanTarget"
        );

        MinecraftClient reconnected = (MinecraftClient) server.connectClient("BanTarget", o -> o.locale("en_US"));
        assertTrue(reconnected.isConnected());
    }

    @Test
    @DisplayName("should expose clickable /unban button in /banlist that restores login")
    void shouldUnbanPlayerViaClickableBanlistButton(TestServer server) {
        // given
        MinecraftClient admin = (MinecraftClient) server.connectClient("BlAdmin");
        MinecraftClient target = (MinecraftClient) server.connectClient("BlTarget");

        admin.expectChat().containsPlain("BlAdmin").within(Duration.ofSeconds(5));
        target.expectChat().containsPlain("BlTarget").within(Duration.ofSeconds(5));
        server.nativeBridge().setOperator("BlAdmin", true);

        // when
        admin.sendCommand("/ban BlTarget 10m ClickableUnbanTest");
        Component banKick = target.awaitDisconnect(Duration.ofSeconds(6));
        assertFalse(ComponentAssertions.plainText(banKick).isBlank());

        long banListMark = admin.mark();
        admin.sendCommand("/banlist");
        ChatMessage banListMsg = admin.expectChat()
                .since(banListMark)
                .containsPlain("BlTarget")
                .containsPlain("Page")
                .within(Duration.ofSeconds(5));

        List<String> unbanCommands = ComponentAssertions.findAllClickValues(banListMsg.component(), ClickEvent.Action.RUN_COMMAND).stream()
                .filter(cmd -> cmd.toLowerCase().contains("unban"))
                .toList();
        assertFalse(unbanCommands.isEmpty(), "Expected clickable /unban command inside /banlist output");

        long unbanConfirmMark = admin.mark();
        admin.sendCommand(unbanCommands.get(0));
        admin.expectChat().since(unbanConfirmMark).containsPlain("unbanned").containsPlain("BlTarget").within(Duration.ofSeconds(5));

        // then
        MinecraftClient reconnectedTarget = (MinecraftClient) server.connectClient("BlTarget");
        assertTrue(reconnectedTarget.isConnected());
    }

    @Test
    @DisplayName("should disconnect connected player with formatted reason on /kick")
    void shouldDisconnectPlayerWithFormattedReasonOnKick(TestServer server) {
        // given
        MinecraftClient admin = (MinecraftClient) server.connectClient("KickAdmin");
        MinecraftClient kickVictim = (MinecraftClient) server.connectClient("KickVictim");

        admin.expectChat().containsPlain("KickAdmin").within(Duration.ofSeconds(5));
        kickVictim.expectChat().containsPlain("KickVictim").within(Duration.ofSeconds(5));
        server.nativeBridge().setOperator("KickAdmin", true);

        // when
        admin.sendCommand("/kick KickVictim LiveKickReasonCheck");
        Component kickReason = kickVictim.awaitDisconnect(Duration.ofSeconds(6));

        // then
        assertTrue(
                ComponentAssertions.plainText(kickReason).contains("LiveKickReasonCheck"),
                "Expected /kick reason to contain LiveKickReasonCheck, got: " + ComponentAssertions.plainText(kickReason)
        );
    }
}
