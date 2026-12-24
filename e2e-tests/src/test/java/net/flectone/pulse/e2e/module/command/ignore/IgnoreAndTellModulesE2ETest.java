package net.flectone.pulse.e2e.module.command.ignore;

import static org.junit.jupiter.api.Assertions.assertTrue;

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
@DisplayName("IgnoreModule, TellModule, ReplyModule, and SpyModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class IgnoreAndTellModulesE2ETest {

    @Test
    @DisplayName("should enforce /ignore across chat, /tell, /reply, /spy, and @mentions")
    void shouldEnforceIgnoreTellReplySpyAndMentionIntersection(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("SocAlice", o -> o.locale("en_US"));
        MinecraftClient bob = (MinecraftClient) server.connectClient("SocBob", o -> o.locale("en_US"));
        MinecraftClient spy = (MinecraftClient) server.connectClient("SocSpy", o -> o.locale("en_US"));

        server.nativeBridge().setOperator("SocSpy", true);
        double y = alice.y();
        server.nativeBridge().teleportPlayer("SocAlice", null, 0, y, 0);
        server.nativeBridge().teleportPlayer("SocBob", null, 10, y, 0);
        server.nativeBridge().teleportPlayer("SocSpy", null, 200, y, 0);

        long spyToggleMark = spy.mark();
        spy.sendCommand("/spy");
        spy.expectChat().since(spyToggleMark).containsPlain("enabled spy mode").within(Duration.ofSeconds(5));

        // when & then
        // 1. /tell reaches Bob and /spy on SocSpy; /reply routes back to Alice
        long bobTellMark = bob.mark();
        long spyTellMark = spy.mark();
        alice.sendCommand("/tell SocBob FirstPrivateMsg");
        bob.expectChat().since(bobTellMark).containsPlain("FirstPrivateMsg").within(Duration.ofSeconds(5));
        spy.expectChat().since(spyTellMark).containsPlain("FirstPrivateMsg").within(Duration.ofSeconds(5));

        long aliceReplyMark = alice.mark();
        long bobReplyMark = bob.mark();
        bob.sendCommand("/reply GotYourMessage");
        alice.expectChat().since(aliceReplyMark).containsPlain("GotYourMessage").within(Duration.ofSeconds(5));
        bob.expectChat().since(bobReplyMark).containsPlain("GotYourMessage").within(Duration.ofSeconds(5));

        // when & then
        // 2. Bob ignores Alice so global chat, mention sound, and /tell are blocked for Bob
        long ignoreMark = bob.mark();
        bob.sendCommand("/ignore SocAlice");
        bob.expectChat().since(ignoreMark).containsPlain("You ignore SocAlice").within(Duration.ofSeconds(5));

        long bobBlockedChatMark = bob.mark();
        long spyGlobalMark = spy.mark();
        int bobSoundMark = bob.sounds().mark();
        alice.sendChat("!IgnoredGlobal @SocBob");
        spy.expectChat().since(spyGlobalMark).containsPlain("IgnoredGlobal").within(Duration.ofSeconds(5));
        bob.expectChat().since(bobBlockedChatMark).containsPlain("IgnoredGlobal").assertAbsentFor(Duration.ofMillis(600));
        assertTrue(
                bob.sounds().since(bobSoundMark).stream().noneMatch(s -> s.soundName().contains("experience_orb.pickup")),
                "Ignored sender must not trigger mention sound on Bob"
        );

        long bobBlockedTellMark = bob.mark();
        long aliceIgnoredFeedbackMark = alice.mark();
        alice.sendCommand("/tell SocBob BlockedDM");
        bob.expectChat().since(bobBlockedTellMark).containsPlain("BlockedDM").assertAbsentFor(Duration.ofMillis(600));
        alice.expectChat().since(aliceIgnoredFeedbackMark).containsPlain("ignores you").within(Duration.ofSeconds(5));

        // when & then
        // 3. Unignore restores /tell immediately
        long unignoreMark = bob.mark();
        bob.sendCommand("/ignore SocAlice");
        bob.expectChat().since(unignoreMark).containsPlain("You unignore SocAlice").within(Duration.ofSeconds(5));

        long restoredMark = bob.mark();
        alice.sendCommand("/tell SocBob BackInTouch");
        bob.expectChat().since(restoredMark).containsPlain("BackInTouch").within(Duration.ofSeconds(5));
    }
}
