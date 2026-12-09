package com.checkmateai.intelligence;

/**
 * Rule-based labels attached to a player's mistake or blunder. Each rule is
 * deterministic and derived from the board plus stored Stockfish output.
 */
public enum WeaknessTag {
    /** The opponent's best reply wins a piece that the move itself left en prise. */
    HUNG_PIECE("TACTICAL"),
    /** A piece was already en prise before the move; the move ignored it and the opponent's best reply wins it. */
    OVERLOOKED_THREAT("TACTICAL"),
    /** The engine's best move was forcing (capture, check or promotion) and a different move was played. */
    MISSED_TACTIC("TACTICAL"),
    /** After the move Stockfish finds a forced mate for the opponent that did not exist before. */
    ALLOWED_MATE("TACTICAL"),
    /** A forced mate was available and the move played lost it. */
    MISSED_MATE("TACTICAL"),
    /** A mistake or blunder with none of the tactical causes above (strategic/positional error). */
    QUIET_ERROR("POSITIONAL");

    private final String category;

    WeaknessTag(String category) {
        this.category = category;
    }

    public String category() {
        return category;
    }
}
