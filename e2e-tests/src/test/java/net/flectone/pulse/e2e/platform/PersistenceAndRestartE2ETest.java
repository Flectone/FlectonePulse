package net.flectone.pulse.e2e.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import java.nio.file.Path;
import java.time.Duration;
import net.flectone.debugstick.common.ChatMessage;
import net.flectone.debugstick.common.ComponentAssertions;
import net.flectone.debugstick.common.Platform;
import net.flectone.debugstick.common.ServerSpec;
import net.flectone.debugstick.common.TestServer;
import net.flectone.debugstick.junit.DebugStick;
import net.flectone.debugstick.minecraft.MinecraftClient;
import net.flectone.debugstick.minecraft.MinecraftVersion;
import net.flectone.pulse.e2e.FlectonePulseTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Tag("e2e")
@DisplayName("Full server restart persistence")
class PersistenceAndRestartE2ETest {

    @Test
    @DisplayName("should preserve mute, ignore, chatcolor, /chatsetting, nickname, and offline mail across a cold server restart")
    void shouldPreservePlayerStatesAcrossFullServerRestart(@TempDir Path persistentServerDir) {
        // given
        // session 1 server spec on a persistent directory
        Path pluginJar = FlectonePulseTestSupport.resolvePluginJar();
        ServerSpec spec = ServerSpec.builder()
                .platform(Platform.PAPER)
                .version(MinecraftVersion.of(ServerVersion.V_1_21_4))
                .workingDirectory(persistentServerDir)
                .plugin(pluginJar)
                .enableBridge(true)
                .build();

        try (DebugStick debugStick = DebugStick.create()) {
            // when
            // session 1 creates persistent player states across 6 subsystems and shuts down
            try (TestServer server = debugStick.startServer(FlectonePulseTestSupport.withSeededLibraries(spec))) {
                FlectonePulseTestSupport.cacheDownloadedLibraries(persistentServerDir, Platform.PAPER);
                MinecraftClient alice = (MinecraftClient) server.connectClient("PersAlice");
                MinecraftClient bob = (MinecraftClient) server.connectClient("PersBob");
                MinecraftClient muted = (MinecraftClient) server.connectClient("PersMuted");
                MinecraftClient mailTarget = (MinecraftClient) server.connectClient("PersMail");

                alice.expectChat().containsPlain("PersAlice").within(Duration.ofSeconds(6));
                bob.expectChat().containsPlain("PersBob").within(Duration.ofSeconds(6));
                muted.expectChat().containsPlain("PersMuted").within(Duration.ofSeconds(6));
                mailTarget.expectChat().containsPlain("PersMail").within(Duration.ofSeconds(6));

                server.nativeBridge().setOperator("PersAlice", true);

                // 1. Disconnect PersMail so PersAlice can queue an offline /mail before restart
                long quitMark = alice.mark();
                mailTarget.disconnect();
                alice.expectChat().since(quitMark).containsPlain("PersMail").containsPlain("←").within(Duration.ofSeconds(5));

                long mailConfirmMark = alice.mark();
                alice.sendCommand("/mail PersMail SurvivedRestartMailPayload");
                alice.expectChat().since(mailConfirmMark).containsPlain("Mail #").containsPlain("SurvivedRestartMailPayload").within(Duration.ofSeconds(5));

                // 2. PersAlice sets nickname, personal 'see' color, ignores PersBob, and disables COMMAND_TELL via /chatsetting GUI
                long nickMark = alice.mark();
                alice.sendCommand("/nickname StarAlice");
                alice.expectChat().since(nickMark).containsPlain("StarAlice").within(Duration.ofSeconds(5));

                long colorMark = alice.mark();
                alice.sendCommand("/chatcolor see #33ccff");
                alice.expectChat().since(colorMark).containsPlain("Your colors:").within(Duration.ofSeconds(5));

                long ignoreMark = alice.mark();
                alice.sendCommand("/ignore PersBob");
                alice.expectChat().since(ignoreMark).containsPlain("You ignore PersBob").within(Duration.ofSeconds(5));

                alice.sendCommand("/chatsetting");
                FlectonePulseTestSupport.LocatedSlot tellSlot = FlectonePulseTestSupport.awaitInventorySlotByName(
                        alice, "Command /tell", Duration.ofSeconds(5)
                );
                assertEquals(ItemTypes.LIME_DYE, tellSlot.item().getType());
                alice.clickWindowSlot(tellSlot.containerId(), tellSlot.slotIndex(), 0);
                alice.inventory().awaitSlot(tellSlot.slotIndex(), item -> item.getType().equals(ItemTypes.RED_DYE), Duration.ofSeconds(5));
                alice.closeWindow(tellSlot.containerId());

                // 3. Mute PersMuted for 30 minutes
                long muteMark = muted.mark();
                server.nativeBridge().executeConsoleCommand("mute PersMuted 30m RestartPersistentMute");
                muted.expectChat().since(muteMark).hasHoverText("RestartPersistentMute").within(Duration.ofSeconds(5));

                FlectonePulseTestSupport.sleepQuietly(Duration.ofMillis(600));
                server.logWatcher().assertNoErrors();
            }

            // then
            // session 2 cold restarts on the exact same server directory and database
            try (TestServer restarted = debugStick.startServer(spec)) {
                MinecraftClient alice = (MinecraftClient) restarted.connectClient("PersAlice");
                MinecraftClient bob = (MinecraftClient) restarted.connectClient("PersBob");
                MinecraftClient muted = (MinecraftClient) restarted.connectClient("PersMuted");
                MinecraftClient speaker = (MinecraftClient) restarted.connectClient("PersSpeaker");

                alice.expectChat().containsPlain("StarAlice").within(Duration.ofSeconds(8));
                bob.expectChat().containsPlain("PersBob").within(Duration.ofSeconds(8));
                muted.expectChat().containsPlain("PersMuted").within(Duration.ofSeconds(8));
                speaker.expectChat().containsPlain("PersSpeaker").within(Duration.ofSeconds(8));

                double y = alice.y();
                restarted.nativeBridge().teleportPlayer("PersAlice", null, 0, y, 0);
                restarted.nativeBridge().teleportPlayer("PersBob", null, 5, y, 0);
                restarted.nativeBridge().teleportPlayer("PersMuted", null, 8, y, 0);
                restarted.nativeBridge().teleportPlayer("PersSpeaker", null, 10, y, 0);

                // 1. Offline /mail queued BEFORE restart is delivered when PersMail reconnects AFTER restart!
                MinecraftClient mailTarget = (MinecraftClient) restarted.connectClient("PersMail");
                mailTarget.expectChat().containsPlain("SurvivedRestartMailPayload").within(Duration.ofSeconds(8));

                // 2. Nickname survived in TabList & chat
                bob.tabList().awaitEntry(
                        "PersAlice",
                        entry -> entry.displayNamePlain().contains("StarAlice"),
                        Duration.ofSeconds(8)
                );

                // 3. Personal /chatcolor see #33ccff survived for PersAlice (and NOT PersBob)
                long aliceColorMark = alice.mark();
                long bobColorMark = bob.mark();
                speaker.sendChat("AfterRestartColorCheck");
                ChatMessage aliceMsg = alice.expectChat()
                        .since(aliceColorMark)
                        .containsPlain("AfterRestartColorCheck")
                        .hasHexColor("#33ccff")
                        .within(Duration.ofSeconds(5));
                ChatMessage bobMsg = bob.expectChat()
                        .since(bobColorMark)
                        .containsPlain("AfterRestartColorCheck")
                        .within(Duration.ofSeconds(5));
                assertTrue(ComponentAssertions.hasHexColor(aliceMsg.component(), "#33ccff"));
                assertFalse(ComponentAssertions.hasHexColor(bobMsg.component(), "#33ccff"));

                // 4. /ignore PersBob survived restart
                long aliceIgnoreMark = alice.mark();
                bob.sendChat("ShouldStillBeIgnoredAfterRestart");
                alice.expectChat().since(aliceIgnoreMark).containsPlain("ShouldStillBeIgnoredAfterRestart").assertAbsentFor(Duration.ofMillis(700));

                // 5. /chatsetting COMMAND_TELL=disabled survived restart (blocks speaker's /tell)
                long aliceTellBlockedMark = alice.mark();
                long speakerRejectMark = speaker.mark();
                speaker.sendCommand("/tell PersAlice StillBlockedByChatSetting");
                speaker.expectChat().since(speakerRejectMark).containsPlain("disabled this feature via /chatsetting").within(Duration.ofSeconds(5));
                alice.expectChat().since(aliceTellBlockedMark).containsPlain("StillBlockedByChatSetting").assertAbsentFor(Duration.ofMillis(700));

                // 6. /mute survived restart (tab lock icon + chat blocked)
                bob.tabList().awaitEntry(
                        "PersMuted",
                        entry -> entry.displayNamePlain().contains("🔒"),
                        Duration.ofSeconds(8)
                );
                long bobMutedMark = bob.mark();
                muted.sendChat("CannotTalkAfterRestartMute");
                bob.expectChat().since(bobMutedMark).containsPlain("CannotTalkAfterRestartMute").assertAbsentFor(Duration.ofMillis(700));

                restarted.logWatcher().assertNoErrors();
            }
        }
    }
}
