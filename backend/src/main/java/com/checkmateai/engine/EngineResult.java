package com.checkmateai.engine;

import java.util.List;

/**
 * Stockfish output for one position. Scores are from the side to move's point
 * of view, exactly as reported by the engine.
 *
 * @param lines    principal variations ordered by multipv index (best first); empty when the
 *                 position has no legal moves
 * @param bestMove the engine's bestmove, or null when there are no legal moves
 */
public record EngineResult(List<Line> lines, String bestMove) {

    public record Line(int multiPv, int depth, Integer cp, Integer mate, List<String> pv) {

        public String firstMove() {
            return pv.isEmpty() ? null : pv.get(0);
        }
    }

    public Line best() {
        return lines.isEmpty() ? null : lines.get(0);
    }

    public Line second() {
        return lines.size() > 1 ? lines.get(1) : null;
    }
}
