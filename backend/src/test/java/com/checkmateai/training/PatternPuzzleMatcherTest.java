package com.checkmateai.training;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class PatternPuzzleMatcherTest {

    private final Puzzle puzzle = new Puzzle(1, 1, 10, "8/8/8/8/8/8/8/K6k w - - 0 1", List.of("a1a2"), "TACTICAL",
            "MISSED_TACTIC,OVERLOOKED_THREAT", "MIDDLEGAME", "QUEEN", "KNIGHT", "BLUNDER", "a1b1", 20);

    @Test
    void matchesTagPieceAndPhasePatterns() {
        assertThat(PatternPuzzleMatcher.matches("OVERLOOKED_THREAT", puzzle)).isTrue();
        assertThat(PatternPuzzleMatcher.matches("OVERLOOKED_THREAT:KNIGHT", puzzle)).isTrue();
        assertThat(PatternPuzzleMatcher.matches("OVERLOOKED_THREAT:BISHOP", puzzle)).isFalse();
        assertThat(PatternPuzzleMatcher.matches("HUNG_PIECE", puzzle)).isFalse();
        assertThat(PatternPuzzleMatcher.matches("PHASE:MIDDLEGAME", puzzle)).isTrue();
        assertThat(PatternPuzzleMatcher.matches("PIECE:QUEEN", puzzle)).isTrue();
        assertThat(PatternPuzzleMatcher.matches("TIME_PRESSURE", puzzle)).isFalse();
    }

    @Test
    void solutionLengthCountsOnlyPlayerMoves() {
        Puzzle threeMoves = new Puzzle(1, 1, 10, "8/8/8/8/8/8/8/K6k w - - 0 1", List.of("a", "b", "c", "d", "e"),
                "TACTICAL", "", "ENDGAME", "ROOK", null, "MISTAKE", "a1b1", 20);
        assertThat(threeMoves.getPlayerMoves()).isEqualTo(3);
    }
}
