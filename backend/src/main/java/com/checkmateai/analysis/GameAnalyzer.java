package com.checkmateai.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import org.springframework.stereotype.Component;

import com.checkmateai.chess.BoardInspector;
import com.checkmateai.engine.ChessEngine;
import com.checkmateai.engine.EngineResult;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Side;

/**
 * Runs Stockfish over every position of a game and derives per-move results.
 * Pure with respect to persistence: it returns values and never writes.
 */
@Component
public class GameAnalyzer {

    public static final int MULTI_PV = 3;
    static final int MAX_LINE = 12;

    private final ChessEngine engine;
    private final AnalysisProperties thresholds;

    public GameAnalyzer(ChessEngine engine, AnalysisProperties thresholds) {
        this.engine = engine;
        this.thresholds = thresholds;
    }

    /** Input move: what was played, and the FENs around it. */
    public record PlayedMove(int ply, String uci, String fenBefore, String fenAfter) {
    }

    /** Engine view of one position, scores from White's point of view. */
    public record PositionEval(Integer cp, Integer mate, String bestMove, List<String> bestLine,
                               String secondMove, Integer secondCp, Integer secondMate, List<EngineLine> lines) {

        public PositionEval(Integer cp, Integer mate, String bestMove, List<String> bestLine,
                            String secondMove, Integer secondCp, Integer secondMate) {
            this(cp, mate, bestMove, bestLine, secondMove, secondCp, secondMate, List.of());
        }
    }

    /** One engine candidate line (MultiPV), score from White's point of view, UCI moves. */
    public record EngineLine(Integer cp, Integer mate, List<String> pv) {
    }

    public record MoveResult(int ply, String color, PositionEval before, PositionEval after,
                             double winBefore, double winAfter, double winLoss, double accuracy,
                             Classification classification, boolean critical) {
    }

    public record GameResult(List<MoveResult> moves, Double whiteAccuracy, Double blackAccuracy) {
    }

    public GameResult analyse(List<PlayedMove> moves, int depth, IntConsumer progress) {
        List<PositionEval> evals = new ArrayList<>(moves.size() + 1);
        evals.add(evaluate(moves.get(0).fenBefore(), depth));
        progress.accept(1);
        for (int i = 0; i < moves.size(); i++) {
            evals.add(evaluate(moves.get(i).fenAfter(), depth));
            progress.accept(i + 2);
        }

        List<MoveResult> results = new ArrayList<>(moves.size());
        double whiteSum = 0;
        int whiteCount = 0;
        double blackSum = 0;
        int blackCount = 0;
        for (int i = 0; i < moves.size(); i++) {
            PlayedMove m = moves.get(i);
            boolean white = m.fenBefore().split(" ")[1].equals("w");
            PositionEval before = evals.get(i);
            PositionEval after = evals.get(i + 1);

            double winBefore = povWin(before.cp(), before.mate(), white);
            double winAfter = povWin(after.cp(), after.mate(), white);
            boolean playedBest = m.uci().equals(before.bestMove());
            double loss = playedBest ? 0 : Math.max(0, winBefore - winAfter);
            double accuracy = WinProbability.moveAccuracy(loss);
            Classification c = Classification.classify(loss, playedBest, thresholds);

            boolean critical = c.isError();
            if (before.secondMove() != null) {
                double winSecond = povWin(before.secondCp(), before.secondMate(), white);
                if (winBefore - winSecond >= thresholds.criticalGap()) {
                    critical = true;
                }
            }

            results.add(new MoveResult(m.ply(), white ? "WHITE" : "BLACK", before, after,
                    round(winBefore), round(winAfter), round(loss), round(accuracy), c, critical));
            if (white) {
                whiteSum += accuracy;
                whiteCount++;
            } else {
                blackSum += accuracy;
                blackCount++;
            }
        }
        return new GameResult(results,
                whiteCount == 0 ? null : round(whiteSum / whiteCount),
                blackCount == 0 ? null : round(blackSum / blackCount));
    }

    /** Evaluates one position. Terminal positions are scored by the rules, everything else by Stockfish. */
    public PositionEval evaluate(String fen, int depth) {
        Board board = BoardInspector.fromFen(fen);
        boolean whiteToMove = board.getSideToMove() == Side.WHITE;
        if (board.isMated()) {
            // Side to move is checkmated. mate == 0 marks a finished game; sign carried by cp.
            return new PositionEval(whiteToMove ? -10_000 : 10_000, 0, null, List.of(), null, null, null);
        }
        if (board.isStaleMate()) {
            return new PositionEval(0, null, null, List.of(), null, null, null);
        }
        EngineResult r = engine.analyse(fen, depth, MULTI_PV);
        EngineResult.Line best = r.best();
        if (best == null) {
            throw new com.checkmateai.engine.EngineException("Stockfish returned no evaluation for " + fen);
        }
        EngineResult.Line second = r.second();
        int sign = whiteToMove ? 1 : -1;
        List<EngineLine> lines = r.lines().stream()
                .filter(l -> !l.pv().isEmpty())
                .map(l -> new EngineLine(l.cp() == null ? null : sign * l.cp(), l.mate() == null ? null : sign * l.mate(),
                        List.copyOf(l.pv().size() > MAX_LINE ? l.pv().subList(0, MAX_LINE) : l.pv())))
                .toList();
        return new PositionEval(
                best.cp() == null ? null : sign * best.cp(),
                best.mate() == null ? null : sign * best.mate(),
                r.bestMove() != null ? r.bestMove() : best.firstMove(),
                best.pv().size() > MAX_LINE ? best.pv().subList(0, MAX_LINE) : best.pv(),
                second == null ? null : second.firstMove(),
                second == null || second.cp() == null ? null : sign * second.cp(),
                second == null || second.mate() == null ? null : sign * second.mate(),
                lines);
    }

    /** Win% for the given side, from a White-POV score. */
    public static double povWin(Integer cp, Integer mate, boolean forWhite) {
        double whiteWin = WinProbability.of(cp, mate);
        return forWhite ? whiteWin : 100 - whiteWin;
    }

    static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
