package net.flectone.pulse.e2e.module.command.whitelist;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import java.time.Duration;
import net.flectone.debugstick.common.ComponentAssertions;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.ServerStatus;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStickTest;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("WhitelistModule and MaintenanceModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class WhitelistAndMaintenanceModulesE2ETest {

    @Test
    @DisplayName("should reject unlisted players on login when /whitelist is enabled and allow them after /whitelistplayer add")
    void shouldEnforceCustomWhitelistLoginGate(TestServer server) {
        // given
        long whitelistOnMark = server.logWatcher().markLogs();
        server.nativeBridge().executeConsoleCommand("whitelist on");

        try {
            server.logWatcher().awaitLogSince(
                    whitelistOnMark,
                    line -> FlectonePulseTestSupport.stripAnsi(line).contains("Whitelist enabled"),
                    Duration.ofSeconds(5),
                    "whitelist on"
            );

            // when & then
            // unlisted player is rejected at login
            Component rejectedReason = server.connectExpectingDisconnect("WlGuest");
            assertFalse(ComponentAssertions.plainText(rejectedReason).isBlank());

            // when & then
            // adding player via /whitelistplayer allows login
            long whitelistAddMark = server.logWatcher().markLogs();
            server.nativeBridge().executeConsoleCommand("whitelistplayer add WlGuest");
            server.logWatcher().awaitLogSince(
                    whitelistAddMark,
                    line -> {
                        String plain = FlectonePulseTestSupport.stripAnsi(line);
                        return plain.contains("WlGuest") && plain.contains("added to the whitelist");
                    },
                    Duration.ofSeconds(5),
                    "whitelistplayer add WlGuest"
            );

            MinecraftClient allowedGuest = (MinecraftClient) server.connectClient("WlGuest");
            assertTrue(allowedGuest.isConnected());
            allowedGuest.disconnect();
        } finally {
            long whitelistOffMark = server.logWatcher().markLogs();
            server.nativeBridge().executeConsoleCommand("whitelist off");
            server.logWatcher().awaitLogSince(
                    whitelistOffMark,
                    line -> FlectonePulseTestSupport.stripAnsi(line).contains("Whitelist disabled"),
                    Duration.ofSeconds(5),
                    "whitelist off"
            );
        }
    }

    @Test
    @DisplayName("should advertise maintenance in status ping, reject regular logins, allow OP bypass, and lift cleanly")
    void shouldEnforceMaintenanceStatusPingLoginRejectionAndOpBypass(TestServer server) {
        // given
        MinecraftClient admin = (MinecraftClient) server.connectClient("MaintAdmin", o -> o.locale("en_US"));
        server.nativeBridge().setOperator("MaintAdmin", true);
        admin.disconnect();
        FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(400));

        // when & then
        long maintenanceOnMark = server.logWatcher().markLogs();
        server.nativeBridge().executeConsoleCommand("maintenance on");
        try {
            server.logWatcher().awaitLogSince(
                    maintenanceOnMark,
                    line -> FlectonePulseTestSupport.stripAnsi(line).contains("Enabled server maintenance"),
                    Duration.ofSeconds(5),
                    "maintenance on"
            );

            ServerStatus status = server.pingStatus();
            assertTrue(
                    status.versionName().toLowerCase().contains("maintenance")
                            || status.descriptionPlain().toLowerCase().contains("maintenance"),
                    "Maintenance ping should advertise maintenance status, got version=" + status.versionName() + ", desc=" + status.descriptionPlain()
            );

            Component kickReason = server.connectExpectingDisconnect("RegularVisitor");
            assertFalse(ComponentAssertions.plainText(kickReason).isBlank());

            MinecraftClient opRejoined = (MinecraftClient) server.connectClient("MaintAdmin", o -> o.locale("en_US"));
            assertTrue(opRejoined.isConnected(), "OP player must be allowed to join while maintenance is active");
            opRejoined.disconnect();
        } finally {
            long maintenanceOffMark = server.logWatcher().markLogs();
            server.nativeBridge().executeConsoleCommand("maintenance end");
            server.logWatcher().awaitLogSince(
                    maintenanceOffMark,
                    line -> FlectonePulseTestSupport.stripAnsi(line).contains("Disabled server maintenance"),
                    Duration.ofSeconds(5),
                    "maintenance end"
            );
        }

        MinecraftClient allowed = (MinecraftClient) server.connectClient("RegularVisitor", o -> o.locale("en_US"));
        assertTrue(allowed.isConnected());
    }
}
