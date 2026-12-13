package com.checkmateai.training;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.analysis.AnalysisQueryService;
import com.checkmateai.chess.BoardInspector;
import com.checkmateai.chess.SanCodec;
import com.checkmateai.common.error.ApiException;
import com.checkmateai.game.Game;
import com.checkmateai.game.GameService;
import com.checkmateai.intelligence.IntelligenceQueryService;
import com.checkmateai.intelligence.IntelligenceQueryService.PatternDto;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;

@Service
public class TrainingService {

    static final Duration REVIEW_AFTER = Duration.ofDays(3);

    public record PatternRef(long id, String code, String title) {
    }

    public record PuzzleSummary(long id, String theme, String phase, String piece, List<String> tags, int playerMoves,
                                String sourceClassification, long gameId, int moveNumber, String opponent,
                                LocalDate gameDate, int attempts, int solved, String lastResult,
                                Instant lastAttemptAt, boolean due, List<PatternRef> patterns) {
    }

    public record PuzzleDto(long id, String fen, String sideToMove, int playerMoves, String theme, String phase,
                            List<String> tags, String sourceClassification, long gameId, int moveNumber,
                            String opponent, LocalDate gameDate, String playedMoveSan, int validatedDepth,
                            int attempts, int solved, List<PatternRef> patterns) {
    }

    public record CheckRequest(List<String> moves, Long timeMs) {
    }

    public enum CheckStatus { CONTINUE, SOLVED, INCORRECT }

    /**
     * {@code lineUci}/{@code lineSan} hold the solution followed by Stockfish's best continuation
     * (from the stored analysis of that position), so the player can see how the idea plays out.
     */
    public record CheckResult(CheckStatus status, String opponentReplyUci, String opponentReplySan,
                              List<String> solutionUci, List<String> solutionSan,
                              List<String> lineUci, List<String> lineSan) {
    }

    /** Most half-moves of the solution plus continuation shown to the player. */
    static final int LINE_PLIES = 10;

    public record Recommendation(long patternId, String code, String title, String category, String confidence,
                                 String status, String advice, int puzzleCount, int puzzlesAttempted,
                                 int puzzlesSolved, Double solveRate, Long nextPuzzleId) {
    }

    public record Overview(int totalPuzzles, int tacticalPuzzles, int positionalPuzzles, int attemptedPuzzles,
                           int totalAttempts, int solvedAttempts, Double solveRate, int dueCount,
                           Long nextPuzzleId, List<Recommendation> recommendations) {
    }

    private final PuzzleRepository puzzles;
    private final PuzzleAttemptRepository attempts;
    private final GameService games;
    private final IntelligenceQueryService intelligence;
    private final AnalysisQueryService analysis;

    TrainingService(PuzzleRepository puzzles, PuzzleAttemptRepository attempts, GameService games,
                    IntelligenceQueryService intelligence, AnalysisQueryService analysis) {
        this.puzzles = puzzles;
        this.attempts = attempts;
        this.games = games;
        this.intelligence = intelligence;
        this.analysis = analysis;
    }

    @Transactional(readOnly = true)
    public Overview overview(long playerId) {
        List<Puzzle> all = puzzles.findByPlayerIdOrderByCreatedAtDesc(playerId);
        Map<Long, List<PuzzleAttempt>> byPuzzle = attemptsByPuzzle(playerId);
        List<PatternDto> patterns = intelligence.activePatterns(playerId);
        List<Puzzle> ordered = prioritise(all, byPuzzle, patterns);

        List<Recommendation> recs = new ArrayList<>();
        for (PatternDto p : patterns) {
            List<Puzzle> matching = ordered.stream().filter(z -> PatternPuzzleMatcher.matches(p.code(), z)).toList();
            int attempted = (int) matching.stream().filter(z -> byPuzzle.containsKey(z.getId())).count();
            int solved = (int) matching.stream()
                    .filter(z -> byPuzzle.getOrDefault(z.getId(), List.of()).stream().anyMatch(PuzzleAttempt::isSolved))
                    .count();
            int matchAttempts = matching.stream().mapToInt(z -> byPuzzle.getOrDefault(z.getId(), List.of()).size()).sum();
            int matchSolvedAttempts = (int) matching.stream()
                    .flatMap(z -> byPuzzle.getOrDefault(z.getId(), List.of()).stream()).filter(PuzzleAttempt::isSolved).count();
            Long next = matching.stream().filter(z -> isDue(byPuzzle.get(z.getId()))).map(Puzzle::getId).findFirst().orElse(null);
            recs.add(new Recommendation(p.id(), p.code(), p.title(), p.category(), p.confidence(), p.status(),
                    PracticeAdvice.forPattern(p.code()), matching.size(), attempted, solved,
                    matchAttempts == 0 ? null : round(100.0 * matchSolvedAttempts / matchAttempts), next));
        }

        int totalAttempts = byPuzzle.values().stream().mapToInt(List::size).sum();
        int solvedAttempts = (int) byPuzzle.values().stream().flatMap(List::stream).filter(PuzzleAttempt::isSolved).count();
        int due = (int) all.stream().filter(z -> isDue(byPuzzle.get(z.getId()))).count();
        Long next = ordered.stream().filter(z -> isDue(byPuzzle.get(z.getId()))).map(Puzzle::getId).findFirst().orElse(null);
        return new Overview(all.size(), (int) all.stream().filter(z -> z.getTheme().equals("TACTICAL")).count(),
                (int) all.stream().filter(z -> z.getTheme().equals("POSITIONAL")).count(), byPuzzle.size(),
                totalAttempts, solvedAttempts, totalAttempts == 0 ? null : round(100.0 * solvedAttempts / totalAttempts),
                due, next, recs);
    }

    public record AttemptPoint(Instant attemptedAt, boolean solved, boolean revealed, long puzzleId,
                               List<String> patternCodes) {
    }

    /** Every recorded puzzle attempt in time order, with the patterns each puzzle trains. */
    @Transactional(readOnly = true)
    public List<AttemptPoint> attemptHistory(long playerId) {
        Map<Long, Puzzle> byId = puzzles.findByPlayerIdOrderByCreatedAtDesc(playerId).stream()
                .collect(Collectors.toMap(Puzzle::getId, z -> z));
        List<PatternDto> patterns = intelligence.activePatterns(playerId);
        return attempts.findByPlayerIdOrderByAttemptedAtAsc(playerId).stream()
                .filter(a -> byId.containsKey(a.getPuzzleId()))
                .map(a -> new AttemptPoint(a.getAttemptedAt(), a.isSolved(), a.isRevealed(), a.getPuzzleId(),
                        patterns.stream().filter(p -> PatternPuzzleMatcher.matches(p.code(), byId.get(a.getPuzzleId())))
                                .map(PatternDto::code).toList()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PuzzleSummary> deck(long playerId, String patternCode, String theme) {
        List<Puzzle> all = puzzles.findByPlayerIdOrderByCreatedAtDesc(playerId);
        Map<Long, List<PuzzleAttempt>> byPuzzle = attemptsByPuzzle(playerId);
        List<PatternDto> patterns = intelligence.activePatterns(playerId);
        Map<Long, Game> gameCache = new HashMap<>();
        return prioritise(all, byPuzzle, patterns).stream()
                .filter(z -> patternCode == null || PatternPuzzleMatcher.matches(patternCode, z))
                .filter(z -> theme == null || z.getTheme().equals(theme))
                .map(z -> summary(z, byPuzzle.getOrDefault(z.getId(), List.of()), patterns,
                        gameCache.computeIfAbsent(z.getGameId(), id -> games.require(playerId, id))))
                .toList();
    }

    @Transactional(readOnly = true)
    public PuzzleDto puzzle(long playerId, long puzzleId) {
        Puzzle z = load(playerId, puzzleId);
        List<PuzzleAttempt> history = attempts.findByPuzzleIdOrderByAttemptedAtAsc(puzzleId);
        Game g = games.require(playerId, z.getGameId());
        Board board = BoardInspector.fromFen(z.getFen());
        return new PuzzleDto(z.getId(), z.getFen(), board.getSideToMove().name(), z.getPlayerMoves(), z.getTheme(),
                z.getPhase(), PatternPuzzleMatcher.tags(z).stream().sorted().toList(), z.getSourceClassification(),
                z.getGameId(), (z.getPly() + 1) / 2, opponent(g), g.getGameDate(),
                SanCodec.uciToSan(z.getFen(), z.getPlayedMoveUci()), z.getValidatedDepth(), history.size(),
                (int) history.stream().filter(PuzzleAttempt::isSolved).count(),
                patternRefs(z, intelligence.activePatterns(playerId)));
    }

    /**
     * Validates the line played so far (player moves and the opponent replies
     * the server supplied). Attempts are recorded only on a final outcome.
     */
    @Transactional
    public CheckResult check(long playerId, long puzzleId, CheckRequest request) {
        Puzzle z = load(playerId, puzzleId);
        List<String> moves = request.moves() == null ? List.of() : request.moves();
        List<String> solution = z.solutionMoves();
        if (moves.isEmpty() || moves.size() % 2 == 0 || moves.size() > solution.size()) {
            throw ApiException.badRequest("INVALID_MOVES", "Submit the line so far, ending with your move");
        }
        for (int i = 0; i < moves.size() - 1; i++) {
            if (!moves.get(i).equals(solution.get(i))) {
                throw ApiException.badRequest("INVALID_MOVES", "Earlier moves do not follow the puzzle line");
            }
        }
        int last = moves.size() - 1;
        String played = moves.get(last);
        boolean correct = played.equals(solution.get(last)) || deliversMate(z.getFen(), moves);
        if (!correct) {
            attempts.save(new PuzzleAttempt(z.getId(), playerId, false, false, String.join(" ", moves), request.timeMs()));
            return answer(playerId, z, CheckStatus.INCORRECT);
        }
        boolean finished = moves.size() == solution.size() || deliversMate(z.getFen(), moves);
        if (finished) {
            attempts.save(new PuzzleAttempt(z.getId(), playerId, true, false, String.join(" ", moves), request.timeMs()));
            return answer(playerId, z, CheckStatus.SOLVED);
        }
        String reply = solution.get(moves.size());
        List<String> san = SanCodec.uciLineToSan(z.getFen(), solution.subList(0, moves.size() + 1), 99);
        return new CheckResult(CheckStatus.CONTINUE, reply, san.get(san.size() - 1), null, null, null, null);
    }

    @Transactional
    public CheckResult reveal(long playerId, long puzzleId, Long timeMs) {
        Puzzle z = load(playerId, puzzleId);
        attempts.save(new PuzzleAttempt(z.getId(), playerId, false, true, "", timeMs));
        return answer(playerId, z, CheckStatus.INCORRECT);
    }

    private boolean deliversMate(String fen, List<String> moves) {
        Board board = BoardInspector.fromFen(fen);
        try {
            for (String uci : moves) {
                Move m = SanCodec.parseUci(board, uci);
                board.doMove(m);
            }
        } catch (IllegalArgumentException e) {
            return false;
        }
        return board.isMated();
    }

    private List<Puzzle> prioritise(List<Puzzle> all, Map<Long, List<PuzzleAttempt>> byPuzzle, List<PatternDto> patterns) {
        List<PatternDto> established = patterns.stream().filter(p -> p.status().equals("ESTABLISHED")).toList();
        Comparator<Puzzle> cmp = Comparator
                .comparingInt((Puzzle z) -> stage(byPuzzle.get(z.getId())))
                .thenComparing(z -> established.stream().noneMatch(p -> PatternPuzzleMatcher.matches(p.code(), z)))
                .thenComparing(Puzzle::getCreatedAt, Comparator.reverseOrder());
        return all.stream().sorted(cmp).collect(Collectors.toList());
    }

    /** 0 = never attempted, 1 = last attempt failed, 2 = solved long ago (review), 3 = recently solved. */
    static int stage(List<PuzzleAttempt> history) {
        if (history == null || history.isEmpty()) {
            return 0;
        }
        PuzzleAttempt last = history.get(history.size() - 1);
        if (!last.isSolved()) {
            return 1;
        }
        return last.getAttemptedAt().isBefore(Instant.now().minus(REVIEW_AFTER)) ? 2 : 3;
    }

    static boolean isDue(List<PuzzleAttempt> history) {
        return stage(history) < 3;
    }

    private PuzzleSummary summary(Puzzle z, List<PuzzleAttempt> history, List<PatternDto> patterns, Game g) {
        PuzzleAttempt last = history.isEmpty() ? null : history.get(history.size() - 1);
        return new PuzzleSummary(z.getId(), z.getTheme(), z.getPhase(), z.getPiece(),
                PatternPuzzleMatcher.tags(z).stream().sorted().toList(), z.getPlayerMoves(),
                z.getSourceClassification(), z.getGameId(), (z.getPly() + 1) / 2, opponent(g), g.getGameDate(),
                history.size(), (int) history.stream().filter(PuzzleAttempt::isSolved).count(),
                last == null ? null : (last.isSolved() ? "SOLVED" : "FAILED"),
                last == null ? null : last.getAttemptedAt(), isDue(history), patternRefs(z, patterns));
    }

    private static List<PatternRef> patternRefs(Puzzle z, List<PatternDto> patterns) {
        return patterns.stream().filter(p -> PatternPuzzleMatcher.matches(p.code(), z))
                .map(p -> new PatternRef(p.id(), p.code(), p.title())).toList();
    }

    private static List<String> solutionSan(Puzzle z) {
        return SanCodec.uciLineToSan(z.getFen(), z.solutionMoves(), 99);
    }

    private CheckResult answer(long playerId, Puzzle z, CheckStatus status) {
        List<String> lineUci = fullLine(z.solutionMoves(), storedBestLine(playerId, z));
        List<String> lineSan = SanCodec.uciLineToSan(z.getFen(), lineUci, lineUci.size());
        return new CheckResult(status, null, null, z.solutionMoves(), solutionSan(z),
                lineUci.subList(0, lineSan.size()), lineSan);
    }

    /** Stockfish's stored best line for the puzzle position, or empty if the game's analysis is gone. */
    private List<String> storedBestLine(long playerId, Puzzle z) {
        return analysis.analyzedMoves(playerId, z.getGameId()).stream()
                .filter(m -> m.ply() == z.getPly())
                .findFirst()
                .map(m -> m.evaluation().getBestLine())
                .filter(line -> line != null && !line.isBlank())
                .map(line -> List.of(line.trim().split("\\s+")))
                .orElse(List.of());
    }

    /**
     * The solution extended by the engine's continuation. The stored line is used only when it begins
     * with the verified solution; otherwise the solution stands alone rather than mixing two analyses.
     */
    static List<String> fullLine(List<String> solution, List<String> engineLine) {
        if (engineLine.size() > solution.size() && engineLine.subList(0, solution.size()).equals(solution)) {
            return List.copyOf(engineLine.subList(0, Math.min(engineLine.size(), Math.max(LINE_PLIES, solution.size()))));
        }
        return solution;
    }

    private static String opponent(Game g) {
        if (g.getPlayerColor() == null) {
            return null;
        }
        return g.getPlayerColor().equals("WHITE") ? g.getBlackName() : g.getWhiteName();
    }

    private Map<Long, List<PuzzleAttempt>> attemptsByPuzzle(long playerId) {
        return attempts.findByPlayerIdOrderByAttemptedAtAsc(playerId).stream()
                .collect(Collectors.groupingBy(PuzzleAttempt::getPuzzleId));
    }

    private Puzzle load(long playerId, long puzzleId) {
        return puzzles.findByIdAndPlayerId(puzzleId, playerId).orElseThrow(() -> ApiException.notFound("Puzzle"));
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
