package com.checkmateai.training;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.analysis.AnalysisProperties;
import com.checkmateai.analysis.AnalysisQueryService;
import com.checkmateai.analysis.AnalysisQueryService.AnalyzedMove;
import com.checkmateai.analysis.GameAnalyzer;
import com.checkmateai.analysis.MoveEvaluation;
import com.checkmateai.chess.BoardInspector;
import com.checkmateai.chess.SanCodec;
import com.checkmateai.engine.ChessEngine;
import com.checkmateai.engine.EngineResult;
import com.checkmateai.game.Game;
import com.checkmateai.game.GameService;
import com.checkmateai.intelligence.IntelligenceService;
import com.checkmateai.intelligence.IntelligenceService.FeatureView;
import com.checkmateai.intelligence.WeaknessTag;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.move.Move;

/**
 * Turns suitable positions from the player's own mistakes into puzzles.
 *
 * <p>A position qualifies only if (1) the player made a mistake or blunder
 * there, (2) Stockfish's best move is clearly better than the second-best
 * move, so there is a single correct answer, (3) the best move keeps a
 * reasonable position, and (4) all of this is confirmed again at a higher
 * depth. The solution extends to further player moves only while each is
 * also unique and forcing.
 */
@Component
public class PuzzleGenerator {

    private static final Logger log = LoggerFactory.getLogger(PuzzleGenerator.class);
    static final int MAX_PUZZLES_PER_GAME = 6;

    private final PuzzleRepository puzzles;
    private final AnalysisQueryService analysis;
    private final IntelligenceService intelligence;
    private final GameService games;
    private final ChessEngine engine;
    private final TrainingProperties props;
    private final AnalysisProperties analysisProps;

    PuzzleGenerator(PuzzleRepository puzzles, AnalysisQueryService analysis, IntelligenceService intelligence,
                    GameService games, ChessEngine engine, TrainingProperties props, AnalysisProperties analysisProps) {
        this.puzzles = puzzles;
        this.analysis = analysis;
        this.intelligence = intelligence;
        this.games = games;
        this.engine = engine;
        this.props = props;
        this.analysisProps = analysisProps;
    }

    @Transactional
    public void removeForGame(long gameId) {
        puzzles.deleteByGameId(gameId);
    }

    /** Generates puzzles for a game; returns the number created. Engine failures skip a candidate rather than guess. */
    @Transactional
    public int generateForGame(long playerId, long gameId) {
        Game game = games.require(playerId, gameId);
        if (game.getPlayerColor() == null) {
            return 0;
        }
        boolean playerWhite = game.getPlayerColor().equals("WHITE");
        List<AnalyzedMove> moves = analysis.analyzedMoves(playerId, gameId);
        Map<Integer, FeatureView> features = intelligence.featuresForGame(gameId).stream()
                .collect(Collectors.toMap(FeatureView::ply, Function.identity()));
        int depth = Math.min(30, analysisProps.defaultDepth() + props.verifyDepthBonus());
        int created = 0;
        for (AnalyzedMove m : moves) {
            if (created >= MAX_PUZZLES_PER_GAME) {
                break;
            }
            MoveEvaluation e = m.evaluation();
            FeatureView f = features.get(m.ply());
            if (f == null || !m.color().equals(game.getPlayerColor()) || !e.getClassification().isError()
                    || !isUniqueCandidate(e, playerWhite)
                    || puzzles.existsByPlayerIdAndGameIdAndPly(playerId, gameId, m.ply())) {
                continue;
            }
            try {
                List<String> solution = buildVerifiedSolution(m.fenBefore(), e.getBestMoveUci(), depth);
                if (solution.isEmpty()) {
                    continue;
                }
                Board board = BoardInspector.fromFen(m.fenBefore());
                boolean forcing = isForcing(board, SanCodec.parseUci(board, solution.get(0)));
                boolean tacticalTag = f.tags().stream().anyMatch(t -> t.category().equals("TACTICAL"));
                String theme = forcing || tacticalTag ? "TACTICAL" : "POSITIONAL";
                String tags = f.tags().stream().map(WeaknessTag::name).sorted().collect(Collectors.joining(","));
                puzzles.save(new Puzzle(playerId, gameId, m.ply(), m.fenBefore(), solution, theme, tags, f.phase(),
                        f.piece(), f.threatPiece(), e.getClassification().name(), m.uci(), depth));
                created++;
            } catch (RuntimeException ex) {
                log.warn("Puzzle verification skipped for game {} ply {}: {}", gameId, m.ply(), ex.getMessage());
            }
        }
        return created;
    }

    /** Cheap filter on stored analysis before spending engine time. */
    boolean isUniqueCandidate(MoveEvaluation e, boolean playerWhite) {
        if (e.getBestMoveUci() == null || e.getSecondMoveUci() == null) {
            return false;
        }
        double best = e.getWinBefore();
        double second = GameAnalyzer.povWin(e.getSecondEvalCp(), e.getSecondMate(), playerWhite);
        return best >= props.minBestWin() && best - second >= props.uniquenessGap();
    }

    /**
     * Re-verifies the key move at {@code depth} and extends the line while
     * further player moves are unique and forcing. Returns an empty list when
     * the deeper search does not confirm a single best move.
     */
    List<String> buildVerifiedSolution(String fen, String expectedBest, int depth) {
        List<String> line = new ArrayList<>();
        Board board = BoardInspector.fromFen(fen);
        for (int k = 0; k < props.maxSolutionPlayerMoves(); k++) {
            EngineResult r = engine.analyse(board.getFen(), depth, 2);
            EngineResult.Line best = r.best();
            if (best == null || best.pv().isEmpty()) {
                break;
            }
            String bestMove = best.firstMove();
            Move move = SanCodec.parseUci(board, bestMove);
            boolean unique = r.second() == null || stmGap(best, r.second()) >= props.uniquenessGap();
            if (k == 0) {
                if (!bestMove.equals(expectedBest) || r.second() == null || !unique) {
                    return List.of();
                }
            } else if (!unique || (!isForcing(board, move) && best.mate() == null)) {
                line.remove(line.size() - 1); // drop the opponent reply: the puzzle ends on the previous player move
                break;
            }
            line.add(bestMove);
            board.doMove(move);
            if (board.isMated() || board.isStaleMate() || best.pv().size() < 2 || k + 1 >= props.maxSolutionPlayerMoves()) {
                break;
            }
            String replyUci = best.pv().get(1);
            Move reply;
            try {
                reply = SanCodec.parseUci(board, replyUci);
            } catch (IllegalArgumentException ex) {
                break;
            }
            board.doMove(reply);
            if (board.legalMoves().isEmpty()) {
                break; // game over after the reply: nothing left for the player to find
            }
            line.add(replyUci);
        }
        return line;
    }

    static boolean isForcing(Board board, Move move) {
        return SanCodec.isCapture(board, move) || SanCodec.givesCheck(board, move)
                || (move.getPromotion() != null && move.getPromotion() != Piece.NONE);
    }

    /** Win% gap between two lines, both scored from the side to move. */
    private static double stmGap(EngineResult.Line best, EngineResult.Line second) {
        return GameAnalyzer.povWin(best.cp(), best.mate(), true) - GameAnalyzer.povWin(second.cp(), second.mate(), true);
    }
}
