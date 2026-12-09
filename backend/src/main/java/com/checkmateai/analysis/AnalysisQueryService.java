package com.checkmateai.analysis;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.chess.SanCodec;
import com.checkmateai.common.error.ApiException;
import com.checkmateai.game.Game;
import com.checkmateai.game.GameMove;
import com.checkmateai.game.GameService;

/** Read API over stored Stockfish results, used by the UI, the intelligence engine, the coach and training. */
@Service
public class AnalysisQueryService {

    public record Thresholds(double inaccuracy, double mistake, double blunder, double criticalGap) {
    }

    public record MoveAnalysisDto(int ply, String color, String san, String uci, String fenBefore, String fenAfter,
                                  Integer evalBeforeCp, Integer mateBefore, Integer evalAfterCp, Integer mateAfter,
                                  String bestMoveUci, String bestMoveSan, List<String> bestLineSan,
                                  String secondMoveSan, double winBefore, double winAfter, double winLoss,
                                  double accuracy, String classification, boolean critical,
                                  List<LineDto> engineLines, LineDto playedLine,
                                  MoveExplainer.Explanation explanation) {
    }

    /**
     * A line the UI can replay from the position before the move. Scores are from White's point of view.
     * {@code rank} is 1-3 for engine candidates and 0 for the line starting with the move actually played.
     */
    public record LineDto(int rank, String moveSan, List<String> san, List<String> uci, Integer evalCp, Integer mate) {
    }

    public record SideSummary(Double accuracy, int best, int good, int inaccuracies, int mistakes, int blunders) {
    }

    public record AnalysisDto(long gameId, String engineName, int depth, String playerColor, SideSummary white,
                              SideSummary black, Integer initialEvalCp, Integer initialMate,
                              List<MoveAnalysisDto> moves, Thresholds thresholds, java.time.Instant analyzedAt) {
    }

    /** Engine data for one move joined with the game move, for downstream modules. */
    public record AnalyzedMove(long evaluationId, int ply, String color, String san, String uci, String fenBefore,
                               String fenAfter, Long clockMs, MoveEvaluation evaluation) {
    }

    private final GameAnalysisRepository analyses;
    private final GameService games;
    private final AnalysisProperties props;

    AnalysisQueryService(GameAnalysisRepository analyses, GameService games, AnalysisProperties props) {
        this.analyses = analyses;
        this.games = games;
        this.props = props;
    }

    @Transactional(readOnly = true)
    public AnalysisDto analysis(long playerId, long gameId) {
        Game game = games.requireWithMoves(playerId, gameId);
        GameAnalysis a = analyses.findWithEvaluations(gameId)
                .orElseThrow(() -> new ApiException(org.springframework.http.HttpStatus.NOT_FOUND, "NOT_ANALYZED",
                        "This game has not been analysed yet"));
        Map<Integer, GameMove> movesByPly = new java.util.HashMap<>();
        game.getMoves().forEach(m -> movesByPly.put(m.getPly(), m));

        List<MoveEvaluation> evals = a.getEvaluations();
        List<MoveAnalysisDto> moves = new java.util.ArrayList<>(evals.size());
        for (int idx = 0; idx < evals.size(); idx++) {
            MoveEvaluation e = evals.get(idx);
            MoveEvaluation next = idx + 1 < evals.size() ? evals.get(idx + 1) : null;
            GameMove gm = movesByPly.get(e.getPly());
            List<String> line = splitLine(e.getBestLine());
            List<String> lineSan = SanCodec.uciLineToSan(gm.getFenBefore(), line, 8);
            List<String> reply = next == null ? List.of() : splitLine(next.getBestLine());

            List<LineDto> engineLines = new java.util.ArrayList<>();
            List<GameAnalyzer.EngineLine> stored = e.getEngineLines();
            if (stored.isEmpty() && !line.isEmpty()) {
                // analyses made before engine lines were stored: fall back to the best line only
                stored = List.of(new GameAnalyzer.EngineLine(e.getEvalBeforeCp(), e.getMateBefore(), line));
            }
            for (int k = 0; k < stored.size(); k++) {
                engineLines.add(toLine(k + 1, gm.getFenBefore(), stored.get(k).pv(), stored.get(k).cp(),
                        stored.get(k).mate()));
            }
            List<String> playedUci = new java.util.ArrayList<>();
            playedUci.add(gm.getUci());
            playedUci.addAll(reply.size() > LINE_LENGTH - 1 ? reply.subList(0, LINE_LENGTH - 1) : reply);
            LineDto playedLine = toLine(0, gm.getFenBefore(), playedUci, e.getEvalAfterCp(), e.getMateAfter());

            MoveExplainer.Explanation explanation = MoveExplainer.explain(new MoveExplainer.Input(
                    gm.getFenBefore(), gm.getUci(), e.getClassification(), line, reply,
                    e.getEvalBeforeCp(), e.getMateBefore(), e.getEvalAfterCp(), e.getMateAfter(), e.getPly()));

            moves.add(new MoveAnalysisDto(e.getPly(), e.getColor(), gm.getSan(), gm.getUci(), gm.getFenBefore(),
                    gm.getFenAfter(), e.getEvalBeforeCp(), e.getMateBefore(), e.getEvalAfterCp(), e.getMateAfter(),
                    e.getBestMoveUci(),
                    e.getBestMoveUci() == null ? null : SanCodec.uciToSan(gm.getFenBefore(), e.getBestMoveUci()),
                    lineSan,
                    e.getSecondMoveUci() == null ? null : SanCodec.uciToSan(gm.getFenBefore(), e.getSecondMoveUci()),
                    e.getWinBefore(), e.getWinAfter(), e.getWinLoss(), e.getAccuracy(),
                    e.getClassification().name(), e.isCritical(), engineLines, playedLine, explanation));
        }

        MoveEvaluation first = a.getEvaluations().isEmpty() ? null : a.getEvaluations().get(0);
        return new AnalysisDto(gameId, a.getEngineName(), a.getDepth(), game.getPlayerColor(),
                summarise(a, "WHITE", a.getWhiteAccuracy()), summarise(a, "BLACK", a.getBlackAccuracy()),
                first == null ? null : first.getEvalBeforeCp(), first == null ? null : first.getMateBefore(),
                moves, thresholds(), a.getCreatedAt());
    }

    /** Stored evaluations joined to moves, ordered by ply; empty if the game is not analysed. */
    @Transactional(readOnly = true)
    public List<AnalyzedMove> analyzedMoves(long playerId, long gameId) {
        Game game = games.requireWithMoves(playerId, gameId);
        Optional<GameAnalysis> a = analyses.findWithEvaluations(gameId);
        if (a.isEmpty()) {
            return List.of();
        }
        Map<Integer, GameMove> movesByPly = new java.util.HashMap<>();
        game.getMoves().forEach(m -> movesByPly.put(m.getPly(), m));
        return a.get().getEvaluations().stream().map(e -> {
            GameMove gm = movesByPly.get(e.getPly());
            return new AnalyzedMove(e.getId(), e.getPly(), e.getColor(), gm.getSan(), gm.getUci(), gm.getFenBefore(),
                    gm.getFenAfter(), gm.getClockMs(), e);
        }).toList();
    }

    private static final int LINE_LENGTH = 10;

    private static List<String> splitLine(String line) {
        return line == null || line.isBlank() ? List.of() : Arrays.asList(line.trim().split(" "));
    }

    /** Converts a UCI line to SAN, keeping only the legal prefix so SAN and UCI stay aligned. */
    private static LineDto toLine(int rank, String fen, List<String> uci, Integer cp, Integer mate) {
        List<String> san = SanCodec.uciLineToSan(fen, uci, LINE_LENGTH);
        List<String> legalUci = List.copyOf(uci.subList(0, san.size()));
        return new LineDto(rank, san.isEmpty() ? null : san.get(0), san, legalUci, cp, mate);
    }

    public Thresholds thresholds() {
        return new Thresholds(props.inaccuracyThreshold(), props.mistakeThreshold(), props.blunderThreshold(),
                props.criticalGap());
    }

    private static SideSummary summarise(GameAnalysis a, String color, Double accuracy) {
        Map<Classification, Integer> counts = new EnumMap<>(Classification.class);
        for (MoveEvaluation e : a.getEvaluations()) {
            if (e.getColor().equals(color)) {
                counts.merge(e.getClassification(), 1, Integer::sum);
            }
        }
        return new SideSummary(accuracy, counts.getOrDefault(Classification.BEST, 0),
                counts.getOrDefault(Classification.GOOD, 0), counts.getOrDefault(Classification.INACCURACY, 0),
                counts.getOrDefault(Classification.MISTAKE, 0), counts.getOrDefault(Classification.BLUNDER, 0));
    }
}
