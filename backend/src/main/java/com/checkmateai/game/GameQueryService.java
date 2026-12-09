package com.checkmateai.game;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.game.GameDtos.GameDetail;
import com.checkmateai.game.GameDtos.GamePage;
import com.checkmateai.game.GameDtos.GameSummary;
import com.checkmateai.game.GameDtos.MoveDto;

/**
 * Read model for game lists. Joins analysis status and the player's own move
 * classification counts so the UI can show a complete row in one request.
 */
@Service
public class GameQueryService {

    public enum Filter { ALL, ANALYZED, NOT_ANALYZED, NEEDS_SIDE }

    private static final String SUMMARY_SELECT = """
            select g.id, g.white_name, g.black_name, g.white_elo, g.black_elo, g.player_color, g.result,
                   g.game_date, g.raw_date, g.eco, g.opening_name, g.time_control, g.ply_count, g.has_clock_data,
                   g.created_at, ga.id as analysis_id,
                   (select j.status from analysis_job j where j.game_id = g.id
                     order by j.created_at desc, j.id desc limit 1) as job_status,
                   case when g.player_color = 'WHITE' then ga.white_accuracy
                        when g.player_color = 'BLACK' then ga.black_accuracy end as player_accuracy,
                   (select count(*) from move_evaluation me where me.analysis_id = ga.id
                     and me.color = g.player_color and me.classification = 'INACCURACY') as inaccuracies,
                   (select count(*) from move_evaluation me where me.analysis_id = ga.id
                     and me.color = g.player_color and me.classification = 'MISTAKE') as mistakes,
                   (select count(*) from move_evaluation me where me.analysis_id = ga.id
                     and me.color = g.player_color and me.classification = 'BLUNDER') as blunders
              from game g
              left join game_analysis ga on ga.game_id = g.id
            """;

    private final JdbcTemplate jdbc;
    private final GameRepository games;

    GameQueryService(JdbcTemplate jdbc, GameRepository games) {
        this.jdbc = jdbc;
        this.games = games;
    }

    @Transactional(readOnly = true)
    public GamePage list(long playerId, Filter filter, String query, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        StringBuilder where = new StringBuilder(" where g.player_id = ?");
        List<Object> args = new ArrayList<>();
        args.add(playerId);
        switch (filter) {
            case ANALYZED -> where.append(" and ga.id is not null");
            case NOT_ANALYZED -> where.append(" and ga.id is null");
            case NEEDS_SIDE -> where.append(" and g.player_color is null");
            default -> { }
        }
        if (query != null && !query.isBlank()) {
            where.append(" and (lower(g.white_name) like ? or lower(g.black_name) like ? or lower(g.opening_name) like ?)");
            String like = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
            args.add(like);
            args.add(like);
            args.add(like);
        }
        Long total = jdbc.queryForObject("select count(*) from game g left join game_analysis ga on ga.game_id = g.id"
                + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add(safePage * safeSize);
        List<GameSummary> items = jdbc.query(SUMMARY_SELECT + where
                        + " order by coalesce(g.game_date, cast(g.created_at as date)) desc, g.id desc limit ? offset ?",
                (rs, i) -> mapSummary(rs), pageArgs.toArray());
        return new GamePage(items, safePage, safeSize, total == null ? 0 : total);
    }

    @Transactional(readOnly = true)
    public GameSummary summary(long playerId, long gameId) {
        List<GameSummary> rows = jdbc.query(SUMMARY_SELECT + " where g.player_id = ? and g.id = ?",
                (rs, i) -> mapSummary(rs), playerId, gameId);
        if (rows.isEmpty()) {
            throw ApiException.notFound("Game");
        }
        return rows.get(0);
    }

    @Transactional(readOnly = true)
    public GameDetail detail(long playerId, long gameId) {
        Game g = games.findWithMoves(gameId, playerId).orElseThrow(() -> ApiException.notFound("Game"));
        List<MoveDto> moves = g.getMoves().stream()
                .map(m -> new MoveDto(m.getPly(), m.getSan(), m.getUci(), m.getFenBefore(), m.getFenAfter(), m.getClockMs()))
                .toList();
        String startFen = moves.isEmpty() ? null : moves.get(0).fenBefore();
        return new GameDetail(summary(playerId, gameId), g.getEvent(), g.getSite(), g.getTermination(),
                g.getOpeningSource(), g.getBaseTimeSeconds(), g.getIncrementSeconds(), startFen, moves, g.getPgn());
    }

    private static GameSummary mapSummary(ResultSet rs) throws SQLException {
        boolean analyzed = rs.getObject("analysis_id") != null;
        String job = rs.getString("job_status");
        String status;
        if (job != null && (job.equals("QUEUED") || job.equals("RUNNING"))) {
            status = job;
        } else if (analyzed) {
            status = "DONE";
        } else if ("FAILED".equals(job)) {
            status = "FAILED";
        } else {
            status = "NONE";
        }
        String color = rs.getString("player_color");
        boolean counts = analyzed && color != null;
        Timestamp created = rs.getTimestamp("created_at");
        java.sql.Date date = rs.getDate("game_date");
        Game outcomeHelper = new Game(null);
        outcomeHelper.setPlayerColor(color);
        outcomeHelper.setResult(rs.getString("result"));
        return new GameSummary(
                rs.getLong("id"), rs.getString("white_name"), rs.getString("black_name"),
                (Integer) rs.getObject("white_elo"), (Integer) rs.getObject("black_elo"),
                color, rs.getString("result"), outcomeHelper.outcome(),
                date == null ? null : date.toLocalDate(), rs.getString("raw_date"),
                rs.getString("eco"), rs.getString("opening_name"), rs.getString("time_control"),
                rs.getInt("ply_count"), rs.getBoolean("has_clock_data"), status,
                rs.getObject("player_accuracy") == null ? null : rs.getDouble("player_accuracy"),
                counts ? rs.getInt("inaccuracies") : null,
                counts ? rs.getInt("mistakes") : null,
                counts ? rs.getInt("blunders") : null,
                created == null ? null : created.toInstant());
    }
}
