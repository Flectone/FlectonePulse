package net.flectone.pulse.module.command.poll;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.UUID;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.command.poll.model.Poll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("PollModule")
class PollModuleTest {

    @Test
    @DisplayName("should enforce single-vote lockout, allow multi-vote toggling, and check bounds/end/repeat")
    void shouldHandleSingleVoteLockoutMultiVoteTogglingAndLifecycle() {
        // given
        FPlayer alice = mockPlayer(1, "Alice");
        FPlayer bob = mockPlayer(2, "Bob");
        long futureEnd = System.currentTimeMillis() + 60_000L;
        Poll singlePoll = new Poll(1, 1, futureEnd, 0L, false, "Best?", List.of("A", "B", "C"));
        Poll multiPoll = new Poll(2, 1, System.currentTimeMillis() - 10L, 1L, true, "Tags?", List.of("X", "Y"));

        // when & then
        // out-of-range options rejected
        assertEquals(-1, singlePoll.vote(alice, -1));
        assertEquals(-1, singlePoll.vote(alice, 3));

        // when & then
        // single-vote lockout
        assertEquals(1, singlePoll.vote(alice, 0));
        assertEquals(-1, singlePoll.vote(alice, 1));
        assertEquals(-1, singlePoll.vote(alice, 0));
        assertEquals(1, singlePoll.vote(bob, 2));
        assertArrayEquals(new int[]{1, 0, 1}, singlePoll.getCountAnswers());
        assertFalse(singlePoll.isEnded());
        assertFalse(singlePoll.repeat());

        // when & then
        // multi-vote toggle on and off
        assertTrue(multiPoll.isEnded());
        assertEquals(1, multiPoll.vote(alice, 0));
        assertEquals(1, multiPoll.vote(alice, 1));
        assertArrayEquals(new int[]{1, 1}, multiPoll.getCountAnswers());
        assertEquals(0, multiPoll.vote(alice, 0));
        assertArrayEquals(new int[]{0, 1}, multiPoll.getCountAnswers());
    }

    private static FPlayer mockPlayer(int id, String name) {
        FPlayer player = mock(FPlayer.class);
        given(player.id()).willReturn(id);
        given(player.name()).willReturn(name);
        given(player.uuid()).willReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        return player;
    }
}
