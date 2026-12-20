package net.flectone.pulse.module.command.minesweeper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.flectone.pulse.module.command.minesweeper.model.Minesweeper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MinesweeperModule")
class MinesweeperModuleTest {

    @Test
    @DisplayName("should guarantee safe first click neighborhood, protect flagged mines, and detect loss")
    void shouldGuaranteeSafeFirstClickProtectFlaggedMinesAndDetectLoss() {
        // given
        Minesweeper board = new Minesweeper(6, 6, 5, 12345);

        // when
        // bounds check and first click at (2, 2)
        Minesweeper.RevealResult first = board.reveal(2, 2);

        // then
        // 3x3 safe zone opened and exact mine count placed
        assertTrue(board.checkBounds(0, 0));
        assertTrue(board.checkBounds(5, 5));
        assertFalse(board.checkBounds(-1, 0));
        assertFalse(board.checkBounds(6, 0));
        assertFalse(first.hitMine());
        assertTrue(first.cellsOpened() >= 9, "3x3 safe zone around first click must open immediately");
        assertEquals(0, board.getAdjacentMineCount()[2][2]);

        int placedMines = 0;
        int mineRow = -1;
        int mineCol = -1;
        for (int r = 0; r < board.getRows(); r++) {
            for (int c = 0; c < board.getColumns(); c++) {
                if (board.getMine()[r][c]) {
                    placedMines++;
                    mineRow = r;
                    mineCol = c;
                }
            }
        }

        assertEquals(5, placedMines);

        // when
        // flagging revealed cell is no-op and flagging mine prevents detonation
        board.toggleFlag(2, 2);
        assertEquals(0, board.getFlaggedCellCount());

        board.toggleFlag(mineRow, mineCol);
        Minesweeper.RevealResult flaggedReveal = board.reveal(mineRow, mineCol);

        // then
        assertEquals(1, board.getFlaggedCellCount());
        assertEquals(0, flaggedReveal.cellsOpened());
        assertFalse(flaggedReveal.hitMine());
        assertEquals(Minesweeper.GameState.IN_PROGRESS, board.getState());

        // when
        // unflagging and revealing mine ends game in LOSE
        board.toggleFlag(mineRow, mineCol);
        Minesweeper.RevealResult boom = board.reveal(mineRow, mineCol);

        // then
        assertEquals(0, board.getFlaggedCellCount());
        assertTrue(boom.hitMine());
        assertEquals(Minesweeper.GameState.LOSE, boom.state());
    }

    @Test
    @DisplayName("should transition to WIN when all safe cells are revealed")
    void shouldTransitionToWinWhenAllSafeCellsAreRevealed() {
        // given
        Minesweeper winBoard = new Minesweeper(5, 5, 3, 777);

        // when
        winBoard.reveal(0, 0);
        for (int r = 0; r < winBoard.getRows(); r++) {
            for (int c = 0; c < winBoard.getColumns(); c++) {
                if (!winBoard.getMine()[r][c] && !winBoard.getRevealed()[r][c]) {
                    winBoard.reveal(r, c);
                }
            }
        }

        // then
        assertEquals(Minesweeper.GameState.WIN, winBoard.getState());
        assertEquals(winBoard.getTotalSafeCellCount(), winBoard.getRevealedSafeCellCount());
    }

    @Test
    @DisplayName("should safely fall back on tight 3x3 board without placing mine on first-click cell")
    void shouldSafelyFallBackOnTight3x3Board() {
        // given
        Minesweeper tinyBoard = new Minesweeper(3, 3, 2, 42);

        // when
        Minesweeper.RevealResult first = tinyBoard.reveal(1, 1);

        // then
        assertFalse(first.hitMine());
        assertFalse(tinyBoard.getMine()[1][1]);
        int tinyMines = 0;
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                if (tinyBoard.getMine()[r][c]) {
                    tinyMines++;
                }
            }
        }

        assertEquals(2, tinyMines);
    }
}
