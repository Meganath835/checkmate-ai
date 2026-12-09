package com.checkmateai.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.checkmateai.chess.SanCodec;
import com.github.bhlangonijr.chesslib.Board;

class MoveExplainerTest {

    private static String fenAfter(String... san) {
        Board b = new Board();
        for (String m : san) {
            b.doMove(SanCodec.parseSan(b, m));
        }
        return b.getFen();
    }

    @Test
    void edgePawnMoveInOpeningIsExplainedAgainstDevelopingMove() {
        String fen = fenAfter("e4", "c5", "c3", "d5", "exd5", "g6", "Bb5+", "Bd7", "Qb3");
        MoveExplainer.Explanation e = MoveExplainer.explain(new MoveExplainer.Input(fen, "a7a6",
                Classification.INACCURACY, List.of("g8f6", "b5c4"), List.of("b5d7", "b8d7"),
                83, null, 149, null, 10));

        assertThat(e).isNotNull();
        assertThat(e.problem()).contains("a6 spends a move on a side pawn").contains("knight on g8")
                .contains("+0.83").contains("+1.49");
        assertThat(e.better()).startsWith("Nf6 was better").contains("develops the knight");
    }

    @Test
    void allowingMateIsReportedWithTheMatingLine() {
        String fen = fenAfter("e4", "e5", "Qh5", "Nc6", "Bc4");
        MoveExplainer.Explanation e = MoveExplainer.explain(new MoveExplainer.Input(fen, "g8f6",
                Classification.BLUNDER, List.of("g7g6", "h5f3"), List.of("h5f7"), 40, null, null, 1, 6));

        assertThat(e.problem()).contains("After Nf6, White has a forced checkmate in 1 (Qxf7#)");
        assertThat(e.better()).startsWith("g6");
    }

    @Test
    void pieceMovedToUnsafeSquareIsNamed() {
        String fen = fenAfter("e4", "e5", "Nf3");
        MoveExplainer.Explanation e = MoveExplainer.explain(new MoveExplainer.Input(fen, "d8g5",
                Classification.BLUNDER, List.of("b8c6"), List.of("f3g5"), 30, null, 900, null, 4));

        assertThat(e.problem()).contains("Qg5 puts the queen on g5 where it isn't safe: White can just take it with Nxg5");
        assertThat(e.better()).contains("Nc6").contains("develops the knight");
    }

    @Test
    void evenTradeIsNotReportedAsLosingAPiece() {
        // Opera game, 4...Bxf3: bishop for knight, White recaptures with the queen
        String fen = fenAfter("e4", "e5", "Nf3", "d6", "d4", "Bg4", "dxe5");
        MoveExplainer.Explanation e = MoveExplainer.explain(new MoveExplainer.Input(fen, "g4f3",
                Classification.INACCURACY, List.of("b8c6", "e5d6"), List.of("d1f3", "d6e5"), 89, null, 175, null, 8));

        assertThat(e.problem()).startsWith("Bxf3 gives up the bishop for the knight on f3. That trade is even")
                .contains("after Qxf3 White's queen comes into play").doesNotContain("isn't safe");
    }

    @Test
    void captureThatWinsMaterialIsNotCalledALoss() {
        // Opera game, 10...cxb5 wins the knight; White only gets a pawn back
        String fen = fenAfter("e4", "e5", "Nf3", "d6", "d4", "Bg4", "dxe5", "Bxf3", "Qxf3", "dxe5", "Bc4", "Nf6",
                "Qb3", "Qe7", "Nc3", "c6", "Bg5", "b5", "Nxb5");
        MoveExplainer.Explanation e = MoveExplainer.explain(new MoveExplainer.Input(fen, "c6b5",
                Classification.INACCURACY, List.of("e7b4", "b3b4", "f8b4", "c2c3", "c6b5"),
                List.of("c4b5", "e8d8", "e1c1", "d8c7"), 512, null, 795, null, 20));

        assertThat(e.problem()).doesNotContain("comes out a pawn ahead")
                .startsWith("cxb5 lets White seize the initiative with Bxb5+");
        assertThat(e.better()).startsWith("Qb4+ was stronger: it comes out even further ahead in material");
    }

    @Test
    void goodMovesGetNoExplanation() {
        String fen = fenAfter("e4");
        assertThat(MoveExplainer.explain(new MoveExplainer.Input(fen, "e7e5", Classification.BEST,
                List.of("e7e5"), List.of(), 30, null, 30, null, 2))).isNull();
    }

    @Test
    void engineLinesRoundTripThroughStorageFormat() {
        List<GameAnalyzer.EngineLine> lines = List.of(
                new GameAnalyzer.EngineLine(35, null, List.of("e2e4", "e7e5")),
                new GameAnalyzer.EngineLine(null, -3, List.of("d2d4")));
        assertThat(MoveEvaluation.decodeLines(MoveEvaluation.encodeLines(lines))).isEqualTo(lines);
    }
}
