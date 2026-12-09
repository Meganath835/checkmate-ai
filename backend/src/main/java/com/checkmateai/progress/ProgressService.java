package com.checkmateai.progress;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.intelligence.IntelligenceQueryService;
import com.checkmateai.intelligence.IntelligenceQueryService.PatternDto;
import com.checkmateai.intelligence.IntelligenceService;
import com.checkmateai.intelligence.PatternDetector;
import com.checkmateai.intelligence.PatternRates;
import com.checkmateai.training.TrainingService;

/**
 * Progress tracking. Comparisons split the player's analysed games
 * chronologically into an earlier and a recent half, and compare rates per
 * 100 opportunities, so a change in the number of games does not masquerade
 * as improvement. Too little data yields INSUFFICIENT_DATA rather than a claim.
 */
@Service
public class ProgressService {

    static final int MIN_GAMES_PER_WINDOW = 3;
    static final int MIN_OPPORTUNITIES_PER_WINDOW = 20;
    static final double IMPROVING_RATIO = 0.7;
    static final double WORSENING_RATIO = 1.3;

    public enum Trend { IMPROVING, STABLE, WORSENING, INSUFFICIENT_DATA }

    public record Window(int games, int occurrences, int opportunities, Double rate, LocalDate from, LocalDate to) {
    }

    public record WeaknessTrend(long patternId, String code, String title, String status, String confidence,
                                String rateUnit, Window earlier, Window recent, Trend trend, String explanation) {
    }

    public record GameBucket(int index, LocalDate from, LocalDate to, int games, int moves, Double accuracy,
                             double errorsPer100, double blundersPer100) {
    }

    public record PuzzleWeek(LocalDate weekStart, int attempts, int solved, double solveRate) {
    }

    public record PuzzleProgress(int totalAttempts, int solved, Double solveRate, Double earlierSolveRate,
                                 Double recentSolveRate, Trend trend, List<PuzzleWeek> weeks) {
    }

    public record ProgressDto(int gamesAnalyzed, List<GameBucket> gameTrend, List<WeaknessTrend> weaknesses,
                              PuzzleProgress puzzles, List<IntelligenceQueryService.ProfileHistoryPoint> profileHistory,
                              String method) {
    }

    private record GameStat(long gameId, LocalDate date, long order, int moves, int errors, int blunders,
                            Double accuracy) {
    }

    private final IntelligenceService intelligence;
    private final IntelligenceQueryService intelligenceQueries;
    private final TrainingService training;
    private final JdbcTemplate jdbc;

    ProgressService(IntelligenceService intelligence, IntelligenceQueryService intelligenceQueries,
                    TrainingService training, JdbcTemplate jdbc) {
        this.intelligence = intelligence;
        this.intelligenceQueries = intelligenceQueries;
        this.training = training;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public ProgressDto progress(long playerId) {
        List<GameStat> games = gameStats(playerId);
        List<PatternDetector.Row> rows = intelligence.historyRows(playerId);
        return new ProgressDto(games.size(), buckets(games), weaknessTrends(playerId, games, rows),
                puzzleProgress(playerId), intelligenceQueries.profileHistory(playerId),
                "Analysed games are ordered by date and split into an earlier and a recent half. Rates are per 100 "
                        + "opportunities. A trend needs at least " + MIN_GAMES_PER_WINDOW + " games and "
                        + MIN_OPPORTUNITIES_PER_WINDOW + " opportunities in each half; a change counts as improving "
                        + "or worsening only when the recent rate is at most 70% or at least 130% of the earlier rate.");
    }

    /** Compact trend used by the dashboard. */
    @Transactional(readOnly = true)
    public List<GameBucket> gameTrend(long playerId) {
        return buckets(gameStats(playerId));
    }

    private List<GameStat> gameStats(long playerId) {
        return jdbc.query("""
                select g.id, coalesce(g.game_date, cast(g.created_at as date)) as d, count(f.id) as moves,
                       sum(case when f.classification in ('MISTAKE','BLUNDER') then 1 else 0 end) as errors,
                       sum(case when f.classification = 'BLUNDER' then 1 else 0 end) as blunders,
                       case when g.player_color = 'WHITE' then ga.white_accuracy else ga.black_accuracy end as acc
                  from game g
                  join game_analysis ga on ga.game_id = g.id
                  join move_feature f on f.game_id = g.id
                 where g.player_id = ? and g.player_color is not null
                 group by g.id, d, g.player_color, ga.white_accuracy, ga.black_accuracy
                 order by d, g.id
                """, (rs, i) -> {
            LocalDate d = rs.getDate("d").toLocalDate();
            long id = rs.getLong("id");
            return new GameStat(id, d, d.toEpochDay() * 10_000_000L + id, rs.getInt("moves"), rs.getInt("errors"),
                    rs.getInt("blunders"), rs.getObject("acc") == null ? null : rs.getDouble("acc"));
        }, playerId);
    }

    /** Groups chronologically ordered games into at most 8 buckets of equal size (minimum 3 games each). */
    static List<GameBucket> buckets(List<GameStat> games) {
        List<GameBucket> out = new ArrayList<>();
        if (games.isEmpty()) {
            return out;
        }
        int size = Math.max(3, (int) Math.ceil(games.size() / 8.0));
        for (int start = 0, idx = 0; start < games.size(); start += size, idx++) {
            List<GameStat> slice = games.subList(start, Math.min(games.size(), start + size));
            int moves = slice.stream().mapToInt(GameStat::moves).sum();
            int errors = slice.stream().mapToInt(GameStat::errors).sum();
            int blunders = slice.stream().mapToInt(GameStat::blunders).sum();
            Double acc = slice.stream().filter(g -> g.accuracy() != null).mapToDouble(GameStat::accuracy).average()
                    .stream().boxed().findFirst().map(ProgressService::round).orElse(null);
            out.add(new GameBucket(idx + 1, slice.get(0).date(), slice.get(slice.size() - 1).date(), slice.size(),
                    moves, acc, moves == 0 ? 0 : round(100.0 * errors / moves),
                    moves == 0 ? 0 : round(100.0 * blunders / moves)));
        }
        return out;
    }

    private List<WeaknessTrend> weaknessTrends(long playerId, List<GameStat> games, List<PatternDetector.Row> rows) {
        List<WeaknessTrend> out = new ArrayList<>();
        int half = games.size() / 2;
        List<GameStat> earlierGames = games.subList(0, half);
        List<GameStat> recentGames = games.subList(half, games.size());
        Set<Long> earlierIds = earlierGames.stream().map(GameStat::gameId).collect(Collectors.toSet());
        Set<Long> recentIds = recentGames.stream().map(GameStat::gameId).collect(Collectors.toSet());
        List<PatternDetector.Row> earlierRows = rows.stream().filter(r -> earlierIds.contains(r.gameId())).toList();
        List<PatternDetector.Row> recentRows = rows.stream().filter(r -> recentIds.contains(r.gameId())).toList();

        for (PatternDto p : intelligenceQueries.activePatterns(playerId)) {
            PatternRates.Count e = PatternRates.count(p.code(), earlierRows);
            PatternRates.Count r = PatternRates.count(p.code(), recentRows);
            Window ew = window(earlierGames, e);
            Window rw = window(recentGames, r);
            Trend trend = trend(earlierGames.size(), e, recentGames.size(), r);
            out.add(new WeaknessTrend(p.id(), p.code(), p.title(), p.status(), p.confidence(), p.rateUnit(), ew, rw,
                    trend, explain(trend, e, r)));
        }
        return out;
    }

    static Trend trend(int earlierGames, PatternRates.Count e, int recentGames, PatternRates.Count r) {
        if (earlierGames < MIN_GAMES_PER_WINDOW || recentGames < MIN_GAMES_PER_WINDOW
                || e.opportunities() < MIN_OPPORTUNITIES_PER_WINDOW || r.opportunities() < MIN_OPPORTUNITIES_PER_WINDOW) {
            return Trend.INSUFFICIENT_DATA;
        }
        double er = e.rate();
        double rr = r.rate();
        if (er == 0) {
            return r.occurrences() >= 2 ? Trend.WORSENING : Trend.STABLE;
        }
        if (rr <= IMPROVING_RATIO * er && e.occurrences() >= 2) {
            return Trend.IMPROVING;
        }
        if (rr >= WORSENING_RATIO * er && r.occurrences() >= 2) {
            return Trend.WORSENING;
        }
        return Trend.STABLE;
    }

    private static String explain(Trend trend, PatternRates.Count e, PatternRates.Count r) {
        return switch (trend) {
            case INSUFFICIENT_DATA -> "Not enough analysed games or opportunities in both periods to judge a trend yet.";
            case IMPROVING -> "Rate fell from " + e.rate() + " to " + r.rate() + " per 100 opportunities ("
                    + e.opportunities() + " vs " + r.opportunities() + " opportunities).";
            case WORSENING -> "Rate rose from " + e.rate() + " to " + r.rate() + " per 100 opportunities ("
                    + e.opportunities() + " vs " + r.opportunities() + " opportunities).";
            case STABLE -> "Rate is broadly unchanged: " + e.rate() + " vs " + r.rate() + " per 100 opportunities.";
        };
    }

    private static Window window(List<GameStat> games, PatternRates.Count c) {
        LocalDate from = games.isEmpty() ? null : games.get(0).date();
        LocalDate to = games.isEmpty() ? null : games.get(games.size() - 1).date();
        return new Window(games.size(), c.occurrences(), c.opportunities(), c.rate(), from, to);
    }

    private PuzzleProgress puzzleProgress(long playerId) {
        List<TrainingService.AttemptPoint> attempts = training.attemptHistory(playerId);
        int solved = (int) attempts.stream().filter(TrainingService.AttemptPoint::solved).count();
        Map<LocalDate, int[]> weeks = new TreeMap<>();
        for (TrainingService.AttemptPoint a : attempts) {
            LocalDate week = a.attemptedAt().atZone(ZoneOffset.UTC).toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            int[] w = weeks.computeIfAbsent(week, k -> new int[2]);
            w[0]++;
            if (a.solved()) {
                w[1]++;
            }
        }
        List<PuzzleWeek> weekList = weeks.entrySet().stream()
                .map(en -> new PuzzleWeek(en.getKey(), en.getValue()[0], en.getValue()[1],
                        round(100.0 * en.getValue()[1] / en.getValue()[0])))
                .sorted(Comparator.comparing(PuzzleWeek::weekStart))
                .toList();
        int half = attempts.size() / 2;
        Double earlier = rate(attempts.subList(0, half));
        Double recent = rate(attempts.subList(half, attempts.size()));
        Trend trend;
        if (half < 5) {
            trend = Trend.INSUFFICIENT_DATA;
        } else if (recent - earlier >= 10) {
            trend = Trend.IMPROVING;
        } else if (earlier - recent >= 10) {
            trend = Trend.WORSENING;
        } else {
            trend = Trend.STABLE;
        }
        return new PuzzleProgress(attempts.size(), solved, attempts.isEmpty() ? null : round(100.0 * solved / attempts.size()),
                earlier, recent, trend, weekList);
    }

    private static Double rate(List<TrainingService.AttemptPoint> list) {
        if (list.isEmpty()) {
            return null;
        }
        return round(100.0 * list.stream().filter(TrainingService.AttemptPoint::solved).count() / list.size());
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
