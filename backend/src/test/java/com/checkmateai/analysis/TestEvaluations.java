package com.checkmateai.analysis;

import java.util.List;

/** Builds MoveEvaluation instances for tests in other packages. */
public final class TestEvaluations {

    private TestEvaluations() {
    }

    public static MoveEvaluation of(Classification c, double winLoss, String bestMove, Integer mateBefore,
                                    Integer mateAfter, Integer evalAfterCp) {
        GameAnalyzer.PositionEval before = new GameAnalyzer.PositionEval(0, mateBefore, bestMove,
                bestMove == null ? List.of() : List.of(bestMove), null, null, null);
        GameAnalyzer.PositionEval after = new GameAnalyzer.PositionEval(evalAfterCp, mateAfter, null, List.of(),
                null, null, null);
        GameAnalyzer.MoveResult r = new GameAnalyzer.MoveResult(1, "WHITE", before, after, 60, 60 - winLoss,
                winLoss, WinProbability.moveAccuracy(winLoss), c, false);
        return new MoveEvaluation(null, r);
    }
}
