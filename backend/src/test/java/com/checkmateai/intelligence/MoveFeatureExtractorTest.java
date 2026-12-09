package com.checkmateai.intelligence;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.checkmateai.analysis.Classification;
import com.checkmateai.analysis.TestEvaluations;
import com.checkmateai.chess.GamePhase;
import com.github.bhlangonijr.chesslib.PieceType;

class MoveFeatureExtractorTest {

    private static MoveFeatureExtractor.Features run(String before, String after, String played, Classification c,
                                                     String best, String reply) {
        return MoveFeatureExtractor.extract(new MoveFeatureExtractor.Input(3, before, after, played,
                TestEvaluations.of(c, c.isError() ? 30 : 6, best, null, null, -300), reply, null, null));
    }

    @Test
    void hangingAPieceWithTheMoveIsTaggedHungPiece() {
        // Nc3-e4?? walks into ...dxe4
        var f = run("rnbqkbnr/ppp1pppp/8/3p4/8/2N5/PPPPPPPP/R1BQKBNR w KQkq - 0 2",
                "rnbqkbnr/ppp1pppp/8/3p4/4N3/8/PPPPPPPP/R1BQKBNR b KQkq - 1 2",
                "c3e4", Classification.BLUNDER, "d2d4", "d5e4");
        assertThat(f.tags()).containsExactly(WeaknessTag.HUNG_PIECE);
        assertThat(f.threatPiece()).isEqualTo(PieceType.KNIGHT);
        assertThat(f.piece()).isEqualTo(PieceType.KNIGHT);
        assertThat(f.facedThreatPiece()).isNull();
        assertThat(f.phase()).isEqualTo(GamePhase.OPENING);
    }

    @Test
    void ignoringAnExistingAttackIsTaggedOverlookedThreat() {
        // the e4 knight is already attacked by d5; White plays a3 and loses it
        var f = run("rnbqkbnr/ppp1pppp/8/3p4/4N3/8/PPPPPPPP/R1BQKBNR w KQkq - 0 3",
                "rnbqkbnr/ppp1pppp/8/3p4/4N3/P7/1PPPPPPP/R1BQKBNR b KQkq - 0 3",
                "a2a3", Classification.BLUNDER, "e4g3", "d5e4");
        assertThat(f.tags()).containsExactly(WeaknessTag.OVERLOOKED_THREAT);
        assertThat(f.threatPiece()).isEqualTo(PieceType.KNIGHT);
        assertThat(f.facedThreatPiece()).isEqualTo(PieceType.KNIGHT);
    }

    @Test
    void notPlayingAnAvailableCaptureIsTaggedMissedTactic() {
        // dxe4 wins a knight; White plays Nf3 instead
        var f = run("rnbqkb1r/pppppppp/8/8/4n3/3P4/PPP2PPP/RNBQKBNR w KQkq - 0 3",
                "rnbqkb1r/pppppppp/8/8/4n3/3P1N2/PPP2PPP/RNBQKB1R b KQkq - 1 3",
                "g1f3", Classification.MISTAKE, "d3e4", "e4f6");
        assertThat(f.tags()).containsExactly(WeaknessTag.MISSED_TACTIC);
    }

    @Test
    void errorWithoutTacticalCauseIsQuietAndInaccuraciesAreNotTagged() {
        String start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
        String afterA3 = "rnbqkbnr/pppppppp/8/8/8/P7/1PPPPPPP/RNBQKBNR b KQkq - 0 1";
        assertThat(run(start, afterA3, "a2a3", Classification.MISTAKE, "e2e4", "e7e5").tags())
                .containsExactly(WeaknessTag.QUIET_ERROR);
        assertThat(run(start, afterA3, "a2a3", Classification.INACCURACY, "e2e4", "e7e5").tags()).isEmpty();
    }

    @Test
    void allowingAForcedMateIsDetectedFromEngineMateScores() {
        String start = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
        String afterA3 = "rnbqkbnr/pppppppp/8/8/8/P7/1PPPPPPP/RNBQKBNR b KQkq - 0 1";
        var f = MoveFeatureExtractor.extract(new MoveFeatureExtractor.Input(1, start, afterA3, "a2a3",
                TestEvaluations.of(Classification.BLUNDER, 50, "e2e4", null, -2, null), "e7e5", null, null));
        assertThat(f.tags()).contains(WeaknessTag.ALLOWED_MATE);
    }

    @Test
    void timePressureThresholdScalesWithBaseTime() {
        assertThat(MoveFeatureExtractor.timePressureThresholdMs(null)).isEqualTo(30_000);
        assertThat(MoveFeatureExtractor.timePressureThresholdMs(60)).isEqualTo(10_000);
        assertThat(MoveFeatureExtractor.timePressureThresholdMs(180)).isEqualTo(18_000);
        assertThat(MoveFeatureExtractor.timePressureThresholdMs(5400)).isEqualTo(60_000);
    }
}
