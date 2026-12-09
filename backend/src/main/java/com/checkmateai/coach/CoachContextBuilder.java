package com.checkmateai.coach;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.checkmateai.analysis.AnalysisQueryService;
import com.checkmateai.analysis.AnalysisQueryService.AnalysisDto;
import com.checkmateai.analysis.AnalysisQueryService.MoveAnalysisDto;
import com.checkmateai.common.error.ApiException;
import com.checkmateai.game.GameDtos.GameSummary;
import com.checkmateai.game.GameQueryService;
import com.checkmateai.intelligence.IntelligenceQueryService;
import com.checkmateai.intelligence.IntelligenceQueryService.PatternDto;
import com.checkmateai.intelligence.IntelligenceQueryService.ProfileDto;
import com.checkmateai.intelligence.IntelligenceService;
import com.checkmateai.intelligence.IntelligenceService.FeatureView;

/**
 * Builds the structured, factual CONTEXT block given to the LLM. Everything
 * here comes from stored Stockfish results and the Player Intelligence Engine;
 * the LLM only explains it.
 */
@Component
class CoachContextBuilder {

    private static final int MAX_CRITICAL_MOMENTS = 14;

    private final IntelligenceQueryService intelligence;
    private final IntelligenceService features;
    private final AnalysisQueryService analysis;
    private final GameQueryService games;

    CoachContextBuilder(IntelligenceQueryService intelligence, IntelligenceService features,
                        AnalysisQueryService analysis, GameQueryService games) {
        this.intelligence = intelligence;
        this.features = features;
        this.analysis = analysis;
        this.games = games;
    }

    String build(long playerId, Long gameId, Integer focusPly) {
        StringBuilder sb = new StringBuilder();
        appendProfile(sb, intelligence.profile(playerId));
        if (gameId != null) {
            appendGame(sb, playerId, gameId, focusPly);
        }
        return sb.toString();
    }

    private void appendProfile(StringBuilder sb, ProfileDto p) {
        sb.append("PLAYER PROFILE (Checkmate AI statistics from Stockfish analysis)\n");
        sb.append("- Games imported: ").append(p.gamesImported()).append("; games analysed with known side: ")
                .append(p.gamesAnalyzed()).append("; player moves analysed: ").append(p.movesAnalyzed()).append('\n');
        if (p.movesAnalyzed() > 0) {
            sb.append("- Average move accuracy: ").append(p.avgAccuracy()).append("%; mistakes+blunders per 100 moves: ")
                    .append(p.errorsPer100()).append("; blunders per 100 moves: ").append(p.blundersPer100()).append('\n');
        }
        sb.append("\nESTABLISHED WEAKNESSES (each supported by at least 3 different games)\n");
        if (p.established().isEmpty()) {
            sb.append("- None established yet").append(p.gamesAnalyzed() < 3 ? " (fewer than 3 games analysed)" : "")
                    .append(".\n");
        }
        p.established().forEach(w -> appendPattern(sb, w));
        sb.append("\nEMERGING SIGNALS (seen in only 2 games; not established)\n");
        if (p.emerging().isEmpty()) {
            sb.append("- None.\n");
        }
        p.emerging().forEach(w -> appendPattern(sb, w));

        if (!p.phases().isEmpty()) {
            sb.append("\nERRORS BY GAME PHASE\n");
            p.phases().forEach(r -> sb.append("- ").append(r.key()).append(": ").append(r.moves()).append(" moves, ")
                    .append(r.mistakes()).append(" mistakes, ").append(r.blunders()).append(" blunders, ")
                    .append(r.errorRate()).append(" errors per 100 moves, avg accuracy ").append(r.avgAccuracy())
                    .append("%\n"));
            sb.append("\nERRORS BY PIECE MOVED\n");
            p.pieces().forEach(r -> sb.append("- ").append(r.key()).append(": ").append(r.moves()).append(" moves, ")
                    .append(r.errorRate()).append(" errors per 100 moves\n"));
        }
        sb.append("\nTIME PRESSURE\n");
        if (p.timePressure() == null) {
            sb.append("- No reliable clock data in the analysed games; time-pressure analysis unavailable.\n");
        } else {
            var t = p.timePressure();
            sb.append("- Games with clock data: ").append(t.gamesWithClock()).append("; low-clock moves: ")
                    .append(t.pressureMoves()).append(" (error rate ").append(t.pressureErrorRate())
                    .append(" per 100); other moves: ").append(t.normalMoves()).append(" (error rate ")
                    .append(t.normalErrorRate()).append(" per 100)\n");
        }
    }

    private static void appendPattern(StringBuilder sb, PatternDto w) {
        sb.append("- ").append(w.title()).append(" [").append(w.category().toLowerCase(Locale.ROOT))
                .append(", confidence ").append(w.confidence().toLowerCase(Locale.ROOT)).append("]: ")
                .append(w.occurrences()).append(" occurrences in ").append(w.distinctGames()).append(" games, ")
                .append(w.rate()).append(' ').append(w.rateUnit());
        if (w.baselineRate() != null) {
            sb.append(" (baseline ").append(w.baselineRate()).append(')');
        }
        sb.append(". ").append(w.description()).append('\n');
    }

    private void appendGame(StringBuilder sb, long playerId, long gameId, Integer focusPly) {
        GameSummary g = games.summary(playerId, gameId);
        sb.append("\nSELECTED GAME #").append(g.id()).append('\n');
        sb.append("- White: ").append(nz(g.white())).append(g.whiteElo() == null ? "" : " (" + g.whiteElo() + ")")
                .append("; Black: ").append(nz(g.black())).append(g.blackElo() == null ? "" : " (" + g.blackElo() + ")")
                .append('\n');
        sb.append("- The player had: ").append(g.playerColor() == null ? "unknown side" : g.playerColor())
                .append("; result ").append(g.result()).append(" (").append(g.outcome()).append(" for the player)\n");
        sb.append("- Opening: ").append(g.opening() == null ? "unknown" : g.opening())
                .append(g.eco() == null ? "" : " (" + g.eco() + ")").append("; date ")
                .append(g.date() == null ? "unknown" : g.date()).append("; time control ")
                .append(g.timeControl() == null ? "unknown" : g.timeControl()).append('\n');

        AnalysisDto a;
        try {
            a = analysis.analysis(playerId, gameId);
        } catch (ApiException e) {
            sb.append("- This game has NOT been analysed by Stockfish yet. No engine facts are available for it.\n");
            return;
        }
        sb.append("- Stockfish: ").append(a.engineName()).append(" at depth ").append(a.depth())
                .append(". Accuracy White ").append(a.white().accuracy()).append("%, Black ")
                .append(a.black().accuracy()).append("%\n");
        sb.append("- White: ").append(a.white().inaccuracies()).append(" inaccuracies, ").append(a.white().mistakes())
                .append(" mistakes, ").append(a.white().blunders()).append(" blunders. Black: ")
                .append(a.black().inaccuracies()).append(" inaccuracies, ").append(a.black().mistakes())
                .append(" mistakes, ").append(a.black().blunders()).append(" blunders.\n");
        sb.append("- Thresholds (win-probability points lost): inaccuracy >= ").append(a.thresholds().inaccuracy())
                .append(", mistake >= ").append(a.thresholds().mistake()).append(", blunder >= ")
                .append(a.thresholds().blunder()).append('\n');

        Map<Integer, FeatureView> tags = features.featuresForGame(gameId).stream()
                .collect(Collectors.toMap(FeatureView::ply, Function.identity()));
        List<MoveAnalysisDto> critical = a.moves().stream()
                .filter(m -> m.critical() || List.of("INACCURACY", "MISTAKE", "BLUNDER").contains(m.classification()))
                .sorted((x, y) -> Double.compare(y.winLoss(), x.winLoss()))
                .limit(MAX_CRITICAL_MOMENTS)
                .sorted((x, y) -> Integer.compare(x.ply(), y.ply()))
                .toList();
        sb.append("\nKEY MOMENTS IN THIS GAME (largest engine swings; move number, side, move played)\n");
        if (critical.isEmpty()) {
            sb.append("- No inaccuracies, mistakes or blunders were found.\n");
        }
        for (MoveAnalysisDto m : critical) {
            appendMove(sb, m, tags.get(m.ply()), false);
        }
        if (focusPly != null) {
            a.moves().stream().filter(m -> m.ply() == focusPly).findFirst().ifPresentOrElse(m -> {
                sb.append("\nFOCUS MOVE (the player is asking about this move)\n");
                appendMove(sb, m, tags.get(m.ply()), true);
            }, () -> sb.append("\nFOCUS MOVE: ply ").append(focusPly).append(" does not exist in this game.\n"));
        }
    }

    private static void appendMove(StringBuilder sb, MoveAnalysisDto m, FeatureView f, boolean detailed) {
        int moveNo = (m.ply() + 1) / 2;
        sb.append("- ").append(moveNo).append(m.color().equals("WHITE") ? ". " : "... ").append(m.san())
                .append(" (").append(m.color().toLowerCase(Locale.ROOT)).append("): ")
                .append(m.classification().toLowerCase(Locale.ROOT))
                .append("; eval before ").append(eval(m.evalBeforeCp(), m.mateBefore()))
                .append(", after ").append(eval(m.evalAfterCp(), m.mateAfter()))
                .append("; win% for mover ").append(m.winBefore()).append(" -> ").append(m.winAfter());
        if (m.bestMoveSan() != null && !m.bestMoveSan().equals(m.san())) {
            sb.append("; Stockfish best: ").append(m.bestMoveSan());
            if (!m.bestLineSan().isEmpty()) {
                sb.append(" (line: ").append(String.join(" ", m.bestLineSan().subList(0, Math.min(6, m.bestLineSan().size()))))
                        .append(')');
            }
        }
        if (m.critical()) {
            sb.append("; critical position");
        }
        if (f != null && !f.tags().isEmpty()) {
            sb.append("; detected causes: ").append(f.tags().stream().map(Enum::name).collect(Collectors.joining(", ")));
            if (f.threatPiece() != null) {
                sb.append(" (piece lost: ").append(f.threatPiece().toLowerCase(Locale.ROOT)).append(')');
            }
        }
        if (detailed) {
            sb.append("\n  FEN before the move: ").append(m.fenBefore());
            if (m.secondMoveSan() != null) {
                sb.append("\n  Stockfish second choice: ").append(m.secondMoveSan());
            }
            if (f != null) {
                sb.append("\n  Phase: ").append(f.phase()).append("; piece moved: ").append(f.piece());
            }
        }
        sb.append('\n');
    }

    static String eval(Integer cp, Integer mate) {
        if (mate != null) {
            if (mate == 0) {
                return cp != null && cp > 0 ? "checkmate (White won)" : "checkmate (Black won)";
            }
            return (mate > 0 ? "M" : "-M") + Math.abs(mate);
        }
        if (cp == null) {
            return "n/a";
        }
        return String.format(Locale.ROOT, "%+.2f", cp / 100.0);
    }

    private static String nz(String v) {
        return v == null ? "unknown" : v;
    }
}
