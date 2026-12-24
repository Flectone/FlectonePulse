package net.flectone.pulse.e2e.module.command.rockpaperscissors;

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
@DisplayName("RockpaperscissorsModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class RockpaperscissorsModuleE2ETest {

    @Test
    @DisplayName("should play a /rockpaperscissors draw round via extracted click events")
    void shouldPlayInteractiveRockPaperScissorsViaExtractedClickEvents(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("RpsAlice");
        MinecraftClient bob = (MinecraftClient) server.connectClient("RpsBob");

        alice.expectChat().containsPlain("RpsAlice").within(Duration.ofSeconds(5));
        bob.expectChat().containsPlain("RpsBob").within(Duration.ofSeconds(5));

        // when
        long rpsAlicePromptMark = alice.mark();
        alice.sendCommand("/rockpaperscissors RpsBob");
        ChatMessage aliceRpsPrompt = alice.expectChat()
                .since(rpsAlicePromptMark)
                .containsPlain("Choose your move")
                .within(Duration.ofSeconds(5));

        List<String> aliceRpsMoves = ComponentAssertions.findAllClickValues(aliceRpsPrompt.component(), ClickEvent.Action.RUN_COMMAND).stream()
                .filter(cmd -> cmd.toLowerCase().contains("rps") || cmd.toLowerCase().contains("rockpaperscissors"))
                .distinct()
                .toList();
        assertFalse(aliceRpsMoves.isEmpty(), "Expected clickable /rps move commands for Alice");

        long rpsBobPromptMark = bob.mark();
        alice.sendCommand(aliceRpsMoves.get(0));
        ChatMessage bobRpsPrompt = bob.expectChat()
                .since(rpsBobPromptMark)
                .containsPlain("Choose your move")
                .within(Duration.ofSeconds(5));

        List<String> bobRpsMoves = ComponentAssertions.findAllClickValues(bobRpsPrompt.component(), ClickEvent.Action.RUN_COMMAND).stream()
                .filter(cmd -> cmd.toLowerCase().contains("rps") || cmd.toLowerCase().contains("rockpaperscissors"))
                .distinct()
                .toList();
        assertFalse(bobRpsMoves.isEmpty(), "Expected clickable /rps move commands for Bob");

        long rpsResultAlice = alice.mark();
        long rpsResultBob = bob.mark();
        bob.sendCommand(bobRpsMoves.get(0));

        // then
        alice.expectChat()
                .since(rpsResultAlice)
                .containsPlain("draw")
                .containsPlain("rock")
                .within(Duration.ofSeconds(5));
        bob.expectChat()
                .since(rpsResultBob)
                .containsPlain("draw")
                .containsPlain("rock")
                .within(Duration.ofSeconds(5));
    }
}
