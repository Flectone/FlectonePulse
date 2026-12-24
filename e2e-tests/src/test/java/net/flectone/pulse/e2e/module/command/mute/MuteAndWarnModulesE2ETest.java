package net.flectone.pulse.e2e.module.command.mute;

import static org.junit.jupiter.api.Assertions.assertFalse;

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
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("MuteModule, MutelistModule, and WarnModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class MuteAndWarnModulesE2ETest {

    @Test
    @DisplayName("should mute chat, /tell, and /me with TabList icon and restore cleanly on /unmute")
    void shouldMuteChatTellMeAddTabIconAndRestoreOnUnmute(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("MutAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("MutBob", o -> o.locale("en_US"));

        double y = alice.y();
        server.nativeBridge().teleportPlayer("MutAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("MutBob", null, 10, y, 0);

        // when & then
        // 1. Mute Alice via console and verify hover reason + TabList 🔒 icon
        long aliceMuteNotice = alice.mark();
        server.nativeBridge().executeConsoleCommand("mute MutAlice 10m SpamTest");
        alice.expectChat().since(aliceMuteNotice).containsPlain("MutAlice").hasHoverText("SpamTest").within(Duration.ofSeconds(5));
        bob.tabList().awaitEntry(
                "MutAlice",
                entry -> entry.displayNamePlain().contains("🔒"),
                Duration.ofSeconds(8)
        );

        // when & then
        // 2. Muted Alice is blocked across local chat, /tell, and /me
        long bobMark = bob.mark();
        long aliceDeniedMark = alice.mark();
        alice.sendChat("ShouldBeMutedChat");
        alice.sendCommand("/tell MutBob ShouldBeMutedTell");
        alice.sendCommand("/me shouldBeMutedMe");

        alice.expectChat().since(aliceDeniedMark).containsPlain("You are muted").within(Duration.ofSeconds(5));
        bob.expectChat().since(bobMark).containsPlain("ShouldBeMuted").assertAbsentFor(Duration.ofMillis(700));

        // when & then
        // 3. Unmute restores chat cleanly
        long aliceUnmuteNotice = alice.mark();
        server.nativeBridge().executeConsoleCommand("unmute MutAlice");
        alice.expectChat().since(aliceUnmuteNotice).containsPlain("unmuted").containsPlain("MutAlice").within(Duration.ofSeconds(5));

        long restoredMark = bob.mark();
        alice.sendChat("FreeToSpeakAgain");
        bob.expectChat().since(restoredMark).containsPlain("FreeToSpeakAgain").within(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("should expose clickable /unmute button in /mutelist that restores player chat")
    void shouldUnmutePlayerViaClickableMutelistButton(TestServer server) {
        // given
        MinecraftClient admin = (MinecraftClient) server.connectClient("MlAdmin");
        MinecraftClient target = (MinecraftClient) server.connectClient("MlTarget");

        admin.expectChat().containsPlain("MlAdmin").within(Duration.ofSeconds(5));
        target.expectChat().containsPlain("MlTarget").within(Duration.ofSeconds(5));

        server.nativeBridge().setOperator("MlAdmin", true);
        double y = admin.y();
        server.nativeBridge().teleportPlayer("MlAdmin", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("MlTarget", null, 6, y, 0);

        long muteMark = target.mark();
        admin.sendCommand("/mute MlTarget 10m ClickableUnmuteTest");
        target.expectChat().since(muteMark).hasHoverText("ClickableUnmuteTest").within(Duration.ofSeconds(5));

        // when
        long muteListMark = admin.mark();
        admin.sendCommand("/mutelist");
        ChatMessage muteListMsg = admin.expectChat()
                .since(muteListMark)
                .containsPlain("MlTarget")
                .containsPlain("Page")
                .within(Duration.ofSeconds(5));

        List<String> unmuteCommands = ComponentAssertions.findAllClickValues(muteListMsg.component(), ClickEvent.Action.RUN_COMMAND).stream()
                .filter(cmd -> cmd.toLowerCase().contains("unmute"))
                .toList();
        assertFalse(unmuteCommands.isEmpty(), "Expected clickable /unmute command inside /mutelist output");

        long unmutedMark = target.mark();
        admin.sendCommand(unmuteCommands.get(0));
        target.expectChat().since(unmutedMark).containsPlain("unmuted").containsPlain("MlTarget").within(Duration.ofSeconds(5));

        // then
        long afterUnmuteChatMark = admin.mark();
        target.sendChat("UnmutedViaMutelistClick");
        admin.expectChat().since(afterUnmuteChatMark).containsPlain("UnmutedViaMutelistClick").within(Duration.ofSeconds(5));
    }

    @Test
    @DisplayName("should escalate two warns into an automatic mute with TabList lock icon")
    void shouldEscalateTwoWarnsIntoAutomaticMute(TestServer server) {
        // given
        MinecraftClient target = (MinecraftClient) server.connectClient("WrnTarget", o -> o.locale("en_US"));
        MinecraftClient observer = (MinecraftClient) server.connectClient("WrnObserver", o -> o.locale("en_US"));

        double y = target.y();
        server.nativeBridge().teleportPlayer("WrnTarget", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("WrnObserver", null, 10, y, 0);

        // when
        long warn1Mark = target.mark();
        server.nativeBridge().executeConsoleCommand("warn WrnTarget 10m FirstStrike");
        target.expectChat().since(warn1Mark).hasHoverText("FirstStrike").within(Duration.ofSeconds(5));

        long warn2Mark = target.mark();
        server.nativeBridge().executeConsoleCommand("warn WrnTarget 10m SecondStrike");
        target.expectChat().since(warn2Mark).hasHoverText("SecondStrike").within(Duration.ofSeconds(5));

        // then
        observer.tabList().awaitEntry("WrnTarget", entry -> entry.displayNamePlain().contains("🔒"), Duration.ofSeconds(8));

        long obsMark = observer.mark();
        target.sendChat("EscalatedMuteBlocked");
        observer.expectChat().since(obsMark).containsPlain("EscalatedMuteBlocked").assertAbsentFor(Duration.ofMillis(600));

        server.nativeBridge().executeConsoleCommand("unmute WrnTarget");
    }
}
