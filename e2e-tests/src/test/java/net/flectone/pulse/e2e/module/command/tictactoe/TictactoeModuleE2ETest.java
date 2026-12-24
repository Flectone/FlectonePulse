package net.flectone.pulse.e2e.module.command.tictactoe;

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
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("e2e")
@DisplayName("TictactoeModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class TictactoeModuleE2ETest {

    @Test
    @DisplayName("should play a full /tictactoe match to completion via extracted click events")
    void shouldPlayInteractiveTicTacToeViaExtractedClickEvents(TestServer server) {
        // given
        MinecraftClient alice = (MinecraftClient) server.connectClient("TttAlice");
        MinecraftClient bob = (MinecraftClient) server.connectClient("TttBob");

        alice.expectChat().containsPlain("TttAlice").within(Duration.ofSeconds(5));
        bob.expectChat().containsPlain("TttBob").within(Duration.ofSeconds(5));

        // when
        // send invite and accept via extracted RUN_COMMAND
        long bobInviteMark = bob.mark();
        alice.sendCommand("/tictactoe TttBob false");
        ChatMessage inviteMsg = bob.expectChat()
                .since(bobInviteMark)
                .containsPlain("TttAlice")
                .containsPlain("tic-tac-toe")
                .within(Duration.ofSeconds(5));

        List<String> acceptCommands = ComponentAssertions.findAllClickValues(inviteMsg.component(), ClickEvent.Action.RUN_COMMAND).stream()
                .filter(cmd -> cmd.toLowerCase().contains("tictactoe"))
                .toList();
        assertFalse(acceptCommands.isEmpty(), "Expected clickable /tictactoe accept command in invite");

        long aliceBoardMark = alice.mark();
        bob.sendCommand(acceptCommands.get(0));
        ChatMessage firstBoard = alice.expectChat()
                .since(aliceBoardMark)
                .containsPlain("Last move (create)")
                .within(Duration.ofSeconds(5));

        List<String> moveCommands = ComponentAssertions.findAllClickValues(firstBoard.component(), ClickEvent.Action.RUN_COMMAND).stream()
                .filter(cmd -> cmd.toLowerCase().contains("tictactoe"))
                .distinct()
                .toList();
        assertTrue(moveCommands.size() >= 9, "Expected 9 clickable board cells in /tictactoe, got: " + moveCommands);

        // when & then
        // Alice wins top row (cells 0, 1, 2) against Bob (cells 3, 4)
        long m1 = bob.mark();
        alice.sendCommand(moveCommands.get(0));
        bob.expectChat().since(m1).containsPlain(lastMoveText(moveCommands.get(0))).within(Duration.ofSeconds(5));

        long m2 = alice.mark();
        bob.sendCommand(moveCommands.get(3));
        alice.expectChat().since(m2).containsPlain(lastMoveText(moveCommands.get(3))).within(Duration.ofSeconds(5));

        long m3 = bob.mark();
        alice.sendCommand(moveCommands.get(1));
        bob.expectChat().since(m3).containsPlain(lastMoveText(moveCommands.get(1))).within(Duration.ofSeconds(5));

        long m4 = alice.mark();
        bob.sendCommand(moveCommands.get(4));
        alice.expectChat().since(m4).containsPlain(lastMoveText(moveCommands.get(4))).within(Duration.ofSeconds(5));

        long winAliceMark = alice.mark();
        long winBobMark = bob.mark();
        alice.sendCommand(moveCommands.get(2));
        alice.expectChat().since(winAliceMark).containsPlain("TttAlice won this game").within(Duration.ofSeconds(5));
        bob.expectChat().since(winBobMark).containsPlain("TttAlice won this game").within(Duration.ofSeconds(5));
    }

    private static String lastMoveText(String moveCommand) {
        String[] parts = moveCommand.trim().split("\\s+");
        return "Last move (" + parts[parts.length - 1] + ")";
    }
}
