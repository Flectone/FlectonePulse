package net.flectone.pulse.e2e.module.command.poll;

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
@DisplayName("PollModule")
@DebugStickTest(
        platform = Platform.PAPER,
        version = ServerVersion.V_1_21_4,
        plugins = FlectonePulseTestSupport.PLUGIN_PLACEHOLDER,
        reuseServer = true
)
class PollModuleE2ETest {

    @Test
    @DisplayName("should run full interactive /poll lifecycle via extracted click events and reject duplicate votes")
    void shouldRunInteractivePollLifecycleViaExtractedClickEvents(TestServer server) {
        // given
        MinecraftClient admin = (MinecraftClient) server.connectClient("PollAdmin");
        MinecraftClient voter = (MinecraftClient) server.connectClient("PollVoter");
        server.nativeBridge().setOperator("PollAdmin", true);

        // when
        // start a single-vote 6-second poll
        long voterPollMark = voter.mark();
        admin.sendCommand("/poll 6s 6s false title=BestPlatform?;Paper;Folia");

        // then
        ChatMessage pollMsg = voter.expectChat()
                .since(voterPollMark)
                .containsPlain("BestPlatform?")
                .containsPlain("Paper")
                .containsPlain("Folia")
                .within(Duration.ofSeconds(6));
        long endMark = voter.mark();

        List<String> voteCommands = ComponentAssertions.findAllClickValues(pollMsg.component(), ClickEvent.Action.RUN_COMMAND).stream()
                .filter(command -> command.toLowerCase().contains("poll"))
                .distinct()
                .toList();
        assertTrue(
                voteCommands.size() >= 2,
                "Expected at least 2 distinct clickable poll vote commands, got: " + voteCommands
        );

        // when & then
        // first vote succeeds and second vote on single-vote poll is rejected
        long vote1Mark = voter.mark();
        voter.sendCommand(voteCommands.get(0));
        ChatMessage firstVoteReply = voter.expectChat().since(vote1Mark).containsPlain("You voted for option").within(Duration.ofSeconds(5));
        assertFalse(firstVoteReply.plainText().isBlank());

        long vote2Mark = voter.mark();
        voter.sendCommand(voteCommands.get(1));
        ChatMessage secondVoteReply = voter.expectChat().since(vote2Mark).containsPlain("already voted").within(Duration.ofSeconds(5));
        assertTrue(
                !secondVoteReply.plainText().equals(firstVoteReply.plainText()),
                "Second vote on single-vote poll should be rejected with a different message, got: " + secondVoteReply.plainText()
        );

        // then
        // poll concludes and broadcasts final results
        voter.expectChat().since(endMark).containsPlain("has ended").containsPlain("BestPlatform?").within(Duration.ofSeconds(12));
    }
}
