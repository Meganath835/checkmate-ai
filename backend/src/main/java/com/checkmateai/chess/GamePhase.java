package com.checkmateai.chess;

import com.github.bhlangonijr.chesslib.Board;

/**
 * Game phase classification (documented rule):
 * <ul>
 *   <li>ENDGAME: combined non-pawn material (N/B=3, R=5, Q=9; 62 at start) is at most 20,
 *       or at most 26 with no queens on the board.</li>
 *   <li>OPENING: not an endgame and within the first 12 full moves.</li>
 *   <li>MIDDLEGAME: everything else.</li>
 * </ul>
 */
public enum GamePhase {
    OPENING, MIDDLEGAME, ENDGAME;

    public static final int OPENING_LAST_FULLMOVE = 12;

    public static GamePhase of(Board board, int ply) {
        int material = BoardInspector.nonPawnMaterial(board);
        int queens = BoardInspector.queenCount(board);
        if (material <= 20 || (queens == 0 && material <= 26)) {
            return ENDGAME;
        }
        int fullMove = (ply + 1) / 2;
        if (fullMove <= OPENING_LAST_FULLMOVE) {
            return OPENING;
        }
        return MIDDLEGAME;
    }
}
