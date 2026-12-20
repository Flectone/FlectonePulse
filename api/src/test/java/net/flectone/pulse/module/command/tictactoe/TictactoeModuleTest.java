package net.flectone.pulse.module.command.tictactoe;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.UUID;
import net.flectone.pulse.model.entity.FPlayer;
import net.flectone.pulse.module.command.tictactoe.model.TicTacToe;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("TictactoeModule")
class TictactoeModuleTest {

    @Test
    @DisplayName("should enforce creation handshake, move validation, diagonal win highlight, and draw")
    void shouldEnforceHandshakeValidationWinHighlightsAndDraw() {
        // given
        FPlayer p1 = mockPlayer(1, "Alice");
        FPlayer p2 = mockPlayer(2, "Bob");
        FPlayer outsider = mockPlayer(3, "Eve");
        TicTacToe game = new TicTacToe(42, 1, 2, false);

        // when & then
        // membership and creation handshake
        assertTrue(game.contains(p1));
        assertTrue(game.contains(p2));
        assertFalse(game.contains(outsider));
        assertFalse(game.move(p1, "0-0"));
        assertTrue(game.move(p2, "create"));
        assertTrue(game.isCreated());
        assertEquals(1, game.getNextPlayer());

        // when & then
        // malformed and out-of-bounds moves keep turn
        assertFalse(game.move(p1, "invalid"));
        assertFalse(game.move(p1, "3-0"));
        assertFalse(game.move(p1, "-1-0"));
        assertFalse(game.move(p1, "a-b"));
        assertEquals(1, game.getNextPlayer());

        // when
        // player 1 plays diagonal win while occupied cell is rejected
        assertTrue(game.move(p1, "0-0"));
        assertFalse(game.move(p2, "0-0"));
        assertTrue(game.move(p2, "0-1"));
        assertTrue(game.move(p1, "1-1"));
        assertTrue(game.move(p2, "0-2"));
        assertTrue(game.move(p1, "2-2"));

        // then
        // winning trio and WIN_OFFSET highlight applied
        assertTrue(game.isWin());
        assertArrayEquals(new int[]{0, 0, 1, 1, 2, 2}, game.getWinningTrio());
        assertEquals(TicTacToe.FIRST_VALUE + TicTacToe.WIN_OFFSET, game.getField()[0][0]);
        assertEquals(TicTacToe.FIRST_VALUE + TicTacToe.WIN_OFFSET, game.getField()[1][1]);
        assertEquals(TicTacToe.FIRST_VALUE + TicTacToe.WIN_OFFSET, game.getField()[2][2]);

        // given
        // fresh board filled without 3-in-a-row
        TicTacToe drawGame = new TicTacToe(43, 1, 2, false);
        drawGame.move(p2, "create");
        String[] drawSequence = {"0-0", "0-1", "0-2", "1-1", "1-0", "1-2", "2-1", "2-0", "2-2"};

        // when
        for (int i = 0; i < drawSequence.length; i++) {
            assertTrue(drawGame.move(i % 2 == 0 ? p1 : p2, drawSequence[i]));
        }

        // then
        assertFalse(drawGame.isWin());
        assertTrue(drawGame.isDraw());
    }

    @Test
    @DisplayName("should mark oldest piece on 3rd move and evict it on 4th move in hard mode")
    void shouldMarkAndEvictOldestPieceInHardMode() {
        // given
        FPlayer p1 = mockPlayer(1, "Alice");
        FPlayer p2 = mockPlayer(2, "Bob");
        TicTacToe hard = new TicTacToe(99, 1, 2, true);
        hard.move(p2, "create");
        hard.move(p1, "0-0");
        hard.move(p2, "2-0");
        hard.move(p1, "0-1");
        hard.move(p2, "2-1");

        // when
        // 3rd move marks oldest piece with negative multiplier
        boolean thirdMove = hard.move(p1, "1-2");
        boolean p2ThirdMove = hard.move(p2, "1-0");

        // then
        assertTrue(thirdMove);
        assertEquals(-TicTacToe.FIRST_VALUE, hard.getField()[0][0]);
        assertFalse(hard.isWin());
        assertTrue(p2ThirdMove);
        assertEquals(-TicTacToe.SECOND_VALUE, hard.getField()[2][0]);

        // when
        // 4th move evicts (0,0) and marks (0,1)
        boolean fourthMove = hard.move(p1, "2-2");

        // then
        assertTrue(fourthMove);
        assertEquals(0, hard.getField()[0][0]);
        assertEquals(-TicTacToe.FIRST_VALUE, hard.getField()[0][1]);
    }

    private static FPlayer mockPlayer(int id, String name) {
        FPlayer player = mock(FPlayer.class);
        given(player.id()).willReturn(id);
        given(player.name()).willReturn(name);
        given(player.uuid()).willReturn(UUID.nameUUIDFromBytes(name.getBytes()));
        return player;
    }
}
