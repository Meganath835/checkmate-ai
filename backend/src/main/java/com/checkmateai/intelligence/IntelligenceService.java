package com.checkmateai.intelligence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.analysis.AnalysisQueryService;
import com.checkmateai.analysis.AnalysisQueryService.AnalyzedMove;
import com.checkmateai.chess.GamePhase;
import com.checkmateai.game.Game;
import com.checkmateai.game.GameService;
import com.github.bhlangonijr.chesslib.PieceType;

/**
 * Player Intelligence Engine. Consumes structured Stockfish results only; it
 * does not depend on the AI coach or on any UI concern.
 */
@Service
public class IntelligenceService {

    private static final Logger log = LoggerFactory.getLogger(IntelligenceService.class);

    private final MoveFeatureRepository features;
    private final WeaknessPatternRepository patterns;
    private final WeaknessEvidenceRepository evidence;
    private final WeaknessSnapshotRepository snapshots;
    private final AnalysisQueryService analysis;
    private final GameService games;
    private final JdbcTemplate jdbc;

    IntelligenceService(MoveFeatureRepository features, WeaknessPatternRepository patterns,
                        WeaknessEvidenceRepository evidence, WeaknessSnapshotRepository snapshots,
                        AnalysisQueryService analysis, GameService games, JdbcTemplate jdbc) {
        this.features = features;
        this.patterns = patterns;
        this.evidence = evidence;
        this.snapshots = snapshots;
        this.analysis = analysis;
        this.games = games;
        this.jdbc = jdbc;
    }

    /** Read-only view of a move's features for other modules (e.g. puzzle selection). */
    public record FeatureView(int ply, String phase, String piece, Set<WeaknessTag> tags, String threatPiece,
                              Boolean timePressure) {
    }

    @Transactional(readOnly = true)
    public List<FeatureView> featuresForGame(long gameId) {
        return features.findByGameIdOrderByPly(gameId).stream()
                .map(f -> new FeatureView(f.getPly(), f.getPhase(), f.getPiece(), f.tagSet(), f.getThreatPiece(),
                        f.getTimePressure()))
                .toList();
    }

    /** (Re)builds the feature rows for one game. Idempotent. */
    @Transactional
    public int processGame(long playerId, long gameId) {
        features.deleteByGameId(gameId);
        Game game = games.require(playerId, gameId);
        if (game.getPlayerColor() == null) {
            return 0; // side unknown: the game cannot describe the player's behaviour
        }
        List<AnalyzedMove> moves = analysis.analyzedMoves(playerId, gameId);
        int stored = 0;
        for (int i = 0; i < moves.size(); i++) {
            AnalyzedMove m = moves.get(i);
            if (!m.color().equals(game.getPlayerColor())) {
                continue;
            }
            String reply = i + 1 < moves.size() ? moves.get(i + 1).evaluation().getBestMoveUci() : null;
            MoveFeatureExtractor.Features f = MoveFeatureExtractor.extract(new MoveFeatureExtractor.Input(
                    m.ply(), m.fenBefore(), m.fenAfter(), m.uci(), m.evaluation(), reply,
                    game.isHasClockData() ? m.clockMs() : null, game.getBaseTimeSeconds()));
            features.save(new MoveFeature(playerId, gameId, m.evaluationId(), m.ply(), f));
            stored++;
        }
        return stored;
    }

    /** Recomputes all weakness patterns from the player's full history and records a snapshot. */
    @Transactional
    public List<PatternDetector.Candidate> recompute(long playerId) {
        List<PatternDetector.Row> rows = loadRows(playerId);
        List<PatternDetector.Candidate> detected = PatternDetector.detect(rows);
        Map<Long, LocalDate> gameDates = gameDates(playerId);
        int gamesAnalyzed = (int) rows.stream().map(PatternDetector.Row::gameId).distinct().count();

        Map<String, WeaknessPattern> existing = new HashMap<>();
        patterns.findByPlayerId(playerId).forEach(p -> existing.put(p.getCode(), p));
        Set<String> keep = new HashSet<>();
        Instant now = Instant.now();

        for (PatternDetector.Candidate c : detected) {
            keep.add(c.code());
            WeaknessPattern p = existing.getOrDefault(c.code(), new WeaknessPattern(playerId, c.code()));
            PatternDetector.Row first = c.evidence().stream().min(Comparator.comparingLong(PatternDetector.Row::order)).orElseThrow();
            PatternDetector.Row last = c.evidence().stream().max(Comparator.comparingLong(PatternDetector.Row::order)).orElseThrow();
            p.apply(c, first.gameId(), gameDates.get(first.gameId()), last.gameId(), gameDates.get(last.gameId()));
            p = patterns.save(p);
            evidence.deleteByPatternId(p.getId());
            for (PatternDetector.Row r : c.evidence()) {
                evidence.save(new WeaknessEvidence(p.getId(), r.featureId(), r.gameId(), r.ply()));
            }
            snapshots.save(new WeaknessSnapshot(playerId, c, gamesAnalyzed, now));
        }
        existing.values().stream().filter(p -> !keep.contains(p.getCode())).forEach(patterns::delete);
        log.info("Player {} profile recomputed: {} games, {} patterns", playerId, gamesAnalyzed, detected.size());
        return detected;
    }

    /** All analysed player moves as detector rows (unordered). Used by progress tracking. */
    @Transactional(readOnly = true)
    public List<PatternDetector.Row> historyRows(long playerId) {
        return loadRows(playerId);
    }

    private List<PatternDetector.Row> loadRows(long playerId) {
        return jdbc.query("""
                select f.id, f.game_id, f.ply, f.phase, f.piece, f.classification, f.win_loss, f.tags,
                       f.threat_piece, f.faced_threat_piece, f.time_pressure,
                       coalesce(g.game_date, cast(g.created_at as date)) as sort_date
                  from move_feature f
                  join game g on g.id = f.game_id
                 where f.player_id = ? and g.player_color is not null
                """, (rs, i) -> {
            LocalDate d = rs.getDate("sort_date").toLocalDate();
            long gameId = rs.getLong("game_id");
            String cls = rs.getString("classification");
            Object tp = rs.getObject("time_pressure");
            return new PatternDetector.Row(
                    rs.getLong("id"), gameId, d.toEpochDay() * 10_000_000L + gameId, rs.getInt("ply"),
                    GamePhase.valueOf(rs.getString("phase")), PieceType.valueOf(rs.getString("piece")),
                    cls.equals("MISTAKE") || cls.equals("BLUNDER"), rs.getDouble("win_loss"),
                    parseTags(rs.getString("tags")),
                    rs.getString("threat_piece") == null ? null : PieceType.valueOf(rs.getString("threat_piece")),
                    rs.getString("faced_threat_piece") == null ? null : PieceType.valueOf(rs.getString("faced_threat_piece")),
                    tp == null ? null : (Boolean) tp);
        }, playerId);
    }

    private Map<Long, LocalDate> gameDates(long playerId) {
        Map<Long, LocalDate> out = new HashMap<>();
        jdbc.query("select id, coalesce(game_date, cast(created_at as date)) d from game where player_id = ?",
                rs -> {
                    out.put(rs.getLong("id"), rs.getDate("d").toLocalDate());
                }, playerId);
        return out;
    }

    static Set<WeaknessTag> parseTags(String tags) {
        Set<WeaknessTag> set = EnumSet.noneOf(WeaknessTag.class);
        if (tags != null && !tags.isBlank()) {
            for (String t : tags.split(",")) {
                set.add(WeaknessTag.valueOf(t));
            }
        }
        return set;
    }
}
