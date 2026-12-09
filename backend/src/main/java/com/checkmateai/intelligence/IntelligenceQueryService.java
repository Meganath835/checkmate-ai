package com.checkmateai.intelligence;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.chess.SanCodec;
import com.checkmateai.common.error.ApiException;

/** Read model for the Player Intelligence dashboard. Every number here is computed from stored rows. */
@Service
public class IntelligenceQueryService {

    public record PatternDto(long id, String code, String category, String title, String description, String phase,
                             String piece, int occurrences, int distinctGames, int opportunities, double rate,
                             Double baselineRate, String rateUnit, String confidence, String status,
                             Long firstSeenGameId, LocalDate firstSeenDate, Long lastSeenGameId,
                             LocalDate lastSeenDate, Instant updatedAt) {
    }

    public record BreakdownRow(String key, int moves, int inaccuracies, int mistakes, int blunders,
                               double errorRate, Double avgAccuracy) {
    }

    public record TimePressureStats(int gamesWithClock, int pressureMoves, int pressureErrors, Double pressureErrorRate,
                                    int normalMoves, int normalErrors, Double normalErrorRate) {
    }

    public record ProfileDto(int gamesImported, int gamesAnalyzed, int gamesNeedingSide, int movesAnalyzed,
                             Double avgAccuracy, double errorsPer100, double blundersPer100,
                             List<PatternDto> established, List<PatternDto> emerging,
                             List<BreakdownRow> phases, List<BreakdownRow> pieces, TimePressureStats timePressure,
                             Instant lastUpdated) {
    }

    public record EvidenceDto(long gameId, int ply, int moveNumber, String color, String san, String fenBefore,
                              String bestMoveSan, String classification, double winLoss, String phase, String piece,
                              String opponent, LocalDate date, String tags) {
    }

    public record SnapshotPoint(Instant computedAt, int gamesAnalyzed, int occurrences, int opportunities,
                                double rate, String confidence, String status) {
    }

    public record PatternDetailDto(PatternDto pattern, List<EvidenceDto> evidence, List<SnapshotPoint> history) {
    }

    private final JdbcTemplate jdbc;
    private final WeaknessPatternRepository patterns;
    private final WeaknessSnapshotRepository snapshots;

    IntelligenceQueryService(JdbcTemplate jdbc, WeaknessPatternRepository patterns,
                             WeaknessSnapshotRepository snapshots) {
        this.jdbc = jdbc;
        this.patterns = patterns;
        this.snapshots = snapshots;
    }

    @Transactional(readOnly = true)
    public ProfileDto profile(long playerId) {
        Map<String, Object> counts = jdbc.queryForMap("""
                select (select count(*) from game where player_id = ?) as imported,
                       (select count(*) from game g join game_analysis a on a.game_id = g.id
                         where g.player_id = ? and g.player_color is not null) as analyzed,
                       (select count(*) from game where player_id = ? and player_color is null) as needs_side
                """, playerId, playerId, playerId);

        Map<String, Object> overall = jdbc.queryForMap("""
                select count(*) as moves,
                       sum(case when f.classification in ('MISTAKE','BLUNDER') then 1 else 0 end) as errors,
                       sum(case when f.classification = 'BLUNDER' then 1 else 0 end) as blunders,
                       avg(me.accuracy) as acc
                  from move_feature f join move_evaluation me on me.id = f.move_evaluation_id
                 where f.player_id = ?
                """, playerId);
        int moves = ((Number) overall.get("moves")).intValue();
        int errors = overall.get("errors") == null ? 0 : ((Number) overall.get("errors")).intValue();
        int blunders = overall.get("blunders") == null ? 0 : ((Number) overall.get("blunders")).intValue();
        Double acc = overall.get("acc") == null ? null : round(((Number) overall.get("acc")).doubleValue());

        List<PatternDto> all = patterns.findByPlayerId(playerId).stream().map(IntelligenceQueryService::toDto).toList();
        List<PatternDto> established = sortPatterns(all.stream().filter(p -> p.status().equals("ESTABLISHED")).toList());
        List<PatternDto> emerging = sortPatterns(all.stream().filter(p -> p.status().equals("EMERGING")).toList());
        Instant last = all.stream().map(PatternDto::updatedAt).max(Instant::compareTo).orElse(null);

        return new ProfileDto(((Number) counts.get("imported")).intValue(), ((Number) counts.get("analyzed")).intValue(),
                ((Number) counts.get("needs_side")).intValue(), moves, acc,
                moves == 0 ? 0 : round(100.0 * errors / moves), moves == 0 ? 0 : round(100.0 * blunders / moves),
                established, emerging, breakdown(playerId, "phase"), breakdown(playerId, "piece"),
                timePressure(playerId), last);
    }

    @Transactional(readOnly = true)
    public List<PatternDto> activePatterns(long playerId) {
        return sortPatterns(patterns.findByPlayerId(playerId).stream().map(IntelligenceQueryService::toDto).toList());
    }

    @Transactional(readOnly = true)
    public PatternDetailDto pattern(long playerId, long patternId) {
        WeaknessPattern p = patterns.findByIdAndPlayerId(patternId, playerId)
                .orElseThrow(() -> ApiException.notFound("Weakness pattern"));
        List<EvidenceDto> ev = jdbc.query("""
                select e.game_id, e.ply, gm.san, gm.fen_before, me.best_move_uci, me.classification, me.win_loss,
                       f.phase, f.piece, f.tags, g.player_color, g.white_name, g.black_name, g.game_date
                  from weakness_evidence e
                  join move_feature f on f.id = e.move_feature_id
                  join move_evaluation me on me.id = f.move_evaluation_id
                  join game g on g.id = e.game_id
                  join game_move gm on gm.game_id = e.game_id and gm.ply = e.ply
                 where e.pattern_id = ?
                 order by coalesce(g.game_date, cast(g.created_at as date)) desc, e.game_id desc, e.ply asc
                 limit 60
                """, (rs, i) -> {
            String fen = rs.getString("fen_before");
            String best = rs.getString("best_move_uci");
            String color = rs.getString("player_color");
            String opponent = "WHITE".equals(color) ? rs.getString("black_name") : rs.getString("white_name");
            java.sql.Date d = rs.getDate("game_date");
            int ply = rs.getInt("ply");
            return new EvidenceDto(rs.getLong("game_id"), ply, (ply + 1) / 2, color, rs.getString("san"), fen,
                    best == null ? null : SanCodec.uciToSan(fen, best), rs.getString("classification"),
                    rs.getDouble("win_loss"), rs.getString("phase"), rs.getString("piece"), opponent,
                    d == null ? null : d.toLocalDate(), rs.getString("tags"));
        }, patternId);
        List<SnapshotPoint> history = snapshots.findByPlayerIdAndPatternCodeOrderByComputedAtAsc(playerId, p.getCode())
                .stream()
                .map(s -> new SnapshotPoint(s.getComputedAt(), s.getGamesAnalyzed(), s.getOccurrences(),
                        s.getOpportunities(), s.getRate(), s.getConfidence(), s.getStatus()))
                .toList();
        return new PatternDetailDto(toDto(p), ev, history);
    }

    public record ProfileHistoryPoint(Instant computedAt, int gamesAnalyzed, int established, int emerging) {
    }

    /** How the profile evolved: one point per recomputation (i.e. each time a new game was processed). */
    @Transactional(readOnly = true)
    public List<ProfileHistoryPoint> profileHistory(long playerId) {
        Map<Instant, List<WeaknessSnapshot>> byTime = new java.util.TreeMap<>();
        snapshots.findByPlayerIdOrderByComputedAtAsc(playerId)
                .forEach(s -> byTime.computeIfAbsent(s.getComputedAt(), k -> new ArrayList<>()).add(s));
        List<ProfileHistoryPoint> out = new ArrayList<>();
        byTime.forEach((t, list) -> out.add(new ProfileHistoryPoint(t, list.get(0).getGamesAnalyzed(),
                (int) list.stream().filter(s -> s.getStatus().equals("ESTABLISHED")).count(),
                (int) list.stream().filter(s -> s.getStatus().equals("EMERGING")).count())));
        return out;
    }

    private List<BreakdownRow> breakdown(long playerId, String column) {
        String col = column.equals("phase") ? "f.phase" : "f.piece";
        return jdbc.query("select " + col + " as k, count(*) as moves,"
                + " sum(case when f.classification = 'INACCURACY' then 1 else 0 end) as inacc,"
                + " sum(case when f.classification = 'MISTAKE' then 1 else 0 end) as mist,"
                + " sum(case when f.classification = 'BLUNDER' then 1 else 0 end) as blun,"
                + " avg(me.accuracy) as acc"
                + " from move_feature f join move_evaluation me on me.id = f.move_evaluation_id"
                + " where f.player_id = ? group by " + col, (rs, i) -> {
            int moves = rs.getInt("moves");
            int mist = rs.getInt("mist");
            int blun = rs.getInt("blun");
            return new BreakdownRow(rs.getString("k"), moves, rs.getInt("inacc"), mist, blun,
                    moves == 0 ? 0 : round(100.0 * (mist + blun) / moves), round(rs.getDouble("acc")));
        }, playerId).stream().sorted((a, b) -> Integer.compare(order(a.key()), order(b.key()))).toList();
    }

    private TimePressureStats timePressure(long playerId) {
        Map<String, Object> r = jdbc.queryForMap("""
                select count(distinct f.game_id) as games,
                       sum(case when f.time_pressure then 1 else 0 end) as p_moves,
                       sum(case when f.time_pressure and f.classification in ('MISTAKE','BLUNDER') then 1 else 0 end) as p_err,
                       sum(case when not f.time_pressure then 1 else 0 end) as n_moves,
                       sum(case when not f.time_pressure and f.classification in ('MISTAKE','BLUNDER') then 1 else 0 end) as n_err
                  from move_feature f where f.player_id = ? and f.time_pressure is not null
                """, playerId);
        int games = ((Number) r.get("games")).intValue();
        if (games == 0) {
            return null; // no reliable clock data: time-pressure analysis is not shown
        }
        int pm = num(r.get("p_moves"));
        int pe = num(r.get("p_err"));
        int nm = num(r.get("n_moves"));
        int ne = num(r.get("n_err"));
        return new TimePressureStats(games, pm, pe, pm == 0 ? null : round(100.0 * pe / pm), nm, ne,
                nm == 0 ? null : round(100.0 * ne / nm));
    }

    static PatternDto toDto(WeaknessPattern p) {
        return new PatternDto(p.getId(), p.getCode(), p.getCategory(), p.getTitle(), p.getDescription(), p.getPhase(),
                p.getPiece(), p.getOccurrences(), p.getDistinctGames(), p.getOpportunities(), p.getRate(),
                p.getBaselineRate(), rateUnit(p), p.getConfidence(), p.getStatus(), p.getFirstSeenGameId(),
                p.getFirstSeenDate(), p.getLastSeenGameId(), p.getLastSeenDate(), p.getUpdatedAt());
    }

    private static String rateUnit(WeaknessPattern p) {
        if (p.getCode().startsWith("OVERLOOKED_THREAT")) {
            return "per 100 positions with a piece under attack";
        }
        return "per 100 moves";
    }

    private static List<PatternDto> sortPatterns(List<PatternDto> list) {
        List<PatternDto> copy = new ArrayList<>(list);
        copy.sort((a, b) -> {
            int c = Integer.compare(confRank(b.confidence()), confRank(a.confidence()));
            if (c != 0) {
                return c;
            }
            c = Integer.compare(b.distinctGames(), a.distinctGames());
            return c != 0 ? c : Integer.compare(b.occurrences(), a.occurrences());
        });
        return copy;
    }

    private static int confRank(String c) {
        return switch (c) {
            case "HIGH" -> 3;
            case "MEDIUM" -> 2;
            default -> 1;
        };
    }

    private static int order(String key) {
        List<String> orderList = List.of("OPENING", "MIDDLEGAME", "ENDGAME", "PAWN", "KNIGHT", "BISHOP", "ROOK", "QUEEN", "KING");
        int i = orderList.indexOf(key);
        return i < 0 ? 99 : i;
    }

    private static int num(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
