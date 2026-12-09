package com.checkmateai.analysis;

public enum Classification {
    BEST, GOOD, INACCURACY, MISTAKE, BLUNDER;

    public boolean isError() {
        return this == MISTAKE || this == BLUNDER;
    }

    public boolean atLeast(Classification other) {
        return ordinal() >= other.ordinal();
    }

    /**
     * Documented thresholds (configurable):
     * BEST when the engine's best move was played or less than 0.5 points were lost;
     * otherwise by win% lost: INACCURACY >= inaccuracy, MISTAKE >= mistake, BLUNDER >= blunder.
     */
    public static Classification classify(double winLoss, boolean playedBest, AnalysisProperties t) {
        if (playedBest || winLoss < 0.5) {
            return BEST;
        }
        if (winLoss >= t.blunderThreshold()) {
            return BLUNDER;
        }
        if (winLoss >= t.mistakeThreshold()) {
            return MISTAKE;
        }
        if (winLoss >= t.inaccuracyThreshold()) {
            return INACCURACY;
        }
        return GOOD;
    }
}
