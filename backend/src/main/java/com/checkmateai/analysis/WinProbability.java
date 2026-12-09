package com.checkmateai.analysis;

/**
 * Converts Stockfish scores to an expected-score percentage (0-100), using the
 * logistic model popularised by Lichess:
 * {@code win% = 50 + 50 * (2 / (1 + e^(-0.00368208 * cp)) - 1)}.
 * Mate scores are mapped to near-certain win/loss.
 */
public final class WinProbability {

    private static final double K = 0.00368208;

    private WinProbability() {
    }

    public static double fromCp(int cp) {
        double clamped = Math.max(-10_000, Math.min(10_000, cp));
        return 50 + 50 * (2 / (1 + Math.exp(-K * clamped)) - 1);
    }

    /** {@code mate} > 0 means the point-of-view side mates; mate == 0 is a finished checkmate whose sign is in cp. */
    public static double of(Integer cp, Integer mate) {
        if (mate != null && mate != 0) {
            return mate > 0 ? 100.0 : 0.0;
        }
        return fromCp(cp == null ? 0 : cp);
    }

    /** Per-move accuracy from win% lost (Lichess formula), clamped to 0-100. */
    public static double moveAccuracy(double winLoss) {
        double acc = 103.1668 * Math.exp(-0.04354 * winLoss) - 3.1669;
        return Math.max(0, Math.min(100, acc));
    }
}
