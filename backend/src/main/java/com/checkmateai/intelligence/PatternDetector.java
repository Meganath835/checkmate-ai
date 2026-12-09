package com.checkmateai.intelligence;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.checkmateai.chess.GamePhase;
import com.github.bhlangonijr.chesslib.PieceType;

/**
 * Transparent, rule-based detection of recurring weaknesses across all of a
 * player's analysed games. Pure function of the feature rows.
 *
 * <p>Rules (documented in docs/05_System_Architecture.md):
 * <ul>
 *   <li>A pattern is only reported when it occurs in at least
 *       {@value #MIN_GAMES_ESTABLISHED} distinct games (ESTABLISHED). Two games
 *       make an EMERGING signal that is shown as "monitoring", never as an
 *       established weakness. A single occurrence is never reported.</li>
 *   <li>Rates are normalised per 100 opportunities so they stay comparable as
 *       game volume changes.</li>
 *   <li>Phase, piece and time-pressure patterns additionally require the rate
 *       to be at least 1.5x (2x for time pressure) the player's own baseline,
 *       with a minimum number of opportunities.</li>
 * </ul>
 */
public final class PatternDetector {

    public static final int MIN_GAMES_ESTABLISHED = 3;
    public static final int MIN_GAMES_EMERGING = 2;
    static final int MIN_PHASE_OR_PIECE_MOVES = 30;
    static final int MIN_PRESSURE_MOVES = 15;
    static final double RELATIVE_FACTOR = 1.5;
    static final double PRESSURE_FACTOR = 2.0;

    private PatternDetector() {
    }

    /** One analysed move of the player. {@code order} sorts games chronologically. */
    public record Row(long featureId, long gameId, long order, int ply, GamePhase phase, PieceType piece,
                      boolean error, double winLoss, Set<WeaknessTag> tags, PieceType threatPiece,
                      PieceType facedThreatPiece, Boolean timePressure) {
    }

    public enum Status { ESTABLISHED, EMERGING }

    public enum Confidence { LOW, MEDIUM, HIGH }

    public record Candidate(String code, String category, String title, String description, GamePhase phase,
                            PieceType piece, int occurrences, int distinctGames, int opportunities, double rate,
                            Double baselineRate, String rateUnit, Confidence confidence, Status status,
                            double impact, List<Row> evidence) {
    }

    public static List<Candidate> detect(List<Row> rows) {
        List<Candidate> out = new ArrayList<>();
        if (rows.isEmpty()) {
            return out;
        }
        int gamesAnalyzed = (int) rows.stream().map(Row::gameId).distinct().count();

        for (WeaknessTag tag : WeaknessTag.values()) {
            Predicate<Row> hasTag = r -> r.tags().contains(tag);
            List<Row> opportunities = tag == WeaknessTag.OVERLOOKED_THREAT
                    ? rows.stream().filter(r -> r.facedThreatPiece() != null).toList()
                    : rows;
            String unit = tag == WeaknessTag.OVERLOOKED_THREAT ? "per 100 positions with a piece under attack"
                    : "per 100 moves";
            addTagCandidate(out, tag.name(), tag, null, rows.stream().filter(hasTag).toList(),
                    opportunities.size(), unit, gamesAnalyzed);

            if (tag == WeaknessTag.HUNG_PIECE || tag == WeaknessTag.OVERLOOKED_THREAT) {
                for (PieceType pt : List.of(PieceType.KNIGHT, PieceType.BISHOP, PieceType.ROOK, PieceType.QUEEN)) {
                    List<Row> occ = rows.stream().filter(hasTag).filter(r -> r.threatPiece() == pt).toList();
                    int opp = tag == WeaknessTag.OVERLOOKED_THREAT
                            ? (int) rows.stream().filter(r -> r.facedThreatPiece() == pt).count()
                            : rows.size();
                    String pieceUnit = tag == WeaknessTag.OVERLOOKED_THREAT
                            ? "per 100 positions with your " + plural(pt) + " under attack" : "per 100 moves";
                    addTagCandidate(out, tag.name() + ":" + pt.name(), tag, pt, occ, opp, pieceUnit, gamesAnalyzed);
                }
            }
        }

        for (GamePhase phase : GamePhase.values()) {
            List<Row> in = rows.stream().filter(r -> r.phase() == phase).toList();
            List<Row> others = rows.stream().filter(r -> r.phase() != phase).toList();
            addRelativeCandidate(out, "PHASE:" + phase.name(), "PHASE",
                    "Higher error rate in the " + phase.name().toLowerCase(Locale.ROOT),
                    "%s%s mistakes or blunders per 100 " + phase.name().toLowerCase(Locale.ROOT)
                            + " moves, compared with %s per 100 moves in other phases.",
                    phase, null, in, others, MIN_PHASE_OR_PIECE_MOVES, RELATIVE_FACTOR, gamesAnalyzed);
        }

        for (PieceType pt : List.of(PieceType.PAWN, PieceType.KNIGHT, PieceType.BISHOP, PieceType.ROOK,
                PieceType.QUEEN, PieceType.KING)) {
            List<Row> in = rows.stream().filter(r -> r.piece() == pt).toList();
            List<Row> others = rows.stream().filter(r -> r.piece() != pt).toList();
            addRelativeCandidate(out, "PIECE:" + pt.name(), "PIECE",
                    "Errors when moving your " + singular(pt),
                    "%s%s of every 100 " + singular(pt) + " moves were mistakes or blunders, compared with %s for other pieces.",
                    null, pt, in, others, MIN_PHASE_OR_PIECE_MOVES, RELATIVE_FACTOR, gamesAnalyzed);
        }

        List<Row> withClock = rows.stream().filter(r -> r.timePressure() != null).toList();
        List<Row> pressure = withClock.stream().filter(r -> r.timePressure()).toList();
        List<Row> calm = withClock.stream().filter(r -> !r.timePressure()).toList();
        addRelativeCandidate(out, "TIME_PRESSURE", "TIME", "More errors under time pressure",
                "%sWith a low clock you made %s mistakes or blunders per 100 moves, compared with %s per 100 moves otherwise.",
                null, null, pressure, calm, MIN_PRESSURE_MOVES, PRESSURE_FACTOR, gamesAnalyzed);

        out.sort(Comparator.comparing(Candidate::status)
                .thenComparing(Candidate::confidence, Comparator.reverseOrder())
                .thenComparing(Candidate::impact, Comparator.reverseOrder()));
        return out;
    }

    private static void addTagCandidate(List<Candidate> out, String code, WeaknessTag tag, PieceType piece,
                                        List<Row> occ, int opportunities, String unit, int gamesAnalyzed) {
        int games = distinctGames(occ);
        if (games < MIN_GAMES_EMERGING || occ.size() < MIN_GAMES_EMERGING || opportunities == 0) {
            return;
        }
        Status status = games >= MIN_GAMES_ESTABLISHED ? Status.ESTABLISHED : Status.EMERGING;
        double rate = round(100.0 * occ.size() / opportunities);
        String title = tagTitle(tag, piece);
        String description = tagDescription(tag, piece, occ.size(), games, opportunities);
        out.add(new Candidate(code, tag.category(), title, description, null, piece, occ.size(), games, opportunities,
                rate, null, unit, confidence(status, games, gamesAnalyzed), status, impact(occ), occ));
    }

    private static void addRelativeCandidate(List<Candidate> out, String code, String category, String title,
                                             String template, GamePhase phase, PieceType piece, List<Row> in,
                                             List<Row> others, int minMoves, double factor, int gamesAnalyzed) {
        if (in.size() < minMoves || others.size() < minMoves) {
            return;
        }
        List<Row> errors = in.stream().filter(Row::error).toList();
        long otherErrors = others.stream().filter(Row::error).count();
        double rate = 100.0 * errors.size() / in.size();
        double baseline = 100.0 * otherErrors / others.size();
        int games = distinctGames(errors);
        boolean elevated = baseline == 0 ? errors.size() >= MIN_GAMES_ESTABLISHED : rate >= factor * baseline;
        if (!elevated || games < MIN_GAMES_EMERGING) {
            return;
        }
        Status status = games >= MIN_GAMES_ESTABLISHED ? Status.ESTABLISHED : Status.EMERGING;
        String description = String.format(Locale.ROOT, template, "", fmt(rate), fmt(baseline))
                + " Based on " + errors.size() + " errors in " + games + " games.";
        out.add(new Candidate(code, category, title, description, phase, piece, errors.size(), games, in.size(),
                round(rate), round(baseline), "per 100 moves", confidence(status, games, gamesAnalyzed), status,
                impact(errors), errors));
    }

    /**
     * Confidence grows with the number of distinct supporting games and the
     * size of the analysed sample: HIGH needs 6+ supporting games out of 10+
     * analysed; MEDIUM needs 4+ out of 6+; everything else is LOW.
     */
    static Confidence confidence(Status status, int supportingGames, int gamesAnalyzed) {
        if (status == Status.EMERGING) {
            return Confidence.LOW;
        }
        if (supportingGames >= 6 && gamesAnalyzed >= 10) {
            return Confidence.HIGH;
        }
        if (supportingGames >= 4 && gamesAnalyzed >= 6) {
            return Confidence.MEDIUM;
        }
        return Confidence.LOW;
    }

    private static String tagTitle(WeaknessTag tag, PieceType piece) {
        String p = piece == null ? null : plural(piece);
        return switch (tag) {
            case HUNG_PIECE -> p == null ? "Leaving pieces unprotected" : "Leaving your " + p + " unprotected";
            case OVERLOOKED_THREAT -> p == null ? "Overlooking opponent threats"
                    : "Overlooking threats against your " + p;
            case MISSED_TACTIC -> "Missing forcing moves";
            case ALLOWED_MATE -> "Allowing mating attacks";
            case MISSED_MATE -> "Missing available checkmates";
            case QUIET_ERROR -> "Strategic (quiet) mistakes";
        };
    }

    private static String tagDescription(WeaknessTag tag, PieceType piece, int occ, int games, int opportunities) {
        String p = piece == null ? "a piece" : "a " + singular(piece);
        String inGames = " This happened " + occ + " times across " + games + " games.";
        return switch (tag) {
            case HUNG_PIECE -> "Your move left " + p + " where the opponent's best reply simply won it." + inGames;
            case OVERLOOKED_THREAT -> "In " + occ + " of " + opportunities + " positions where "
                    + (piece == null ? "one of your pieces" : "your " + singular(piece))
                    + " was already under attack, your move did not deal with the threat and the opponent's best reply won material."
                    + " Seen in " + games + " games.";
            case MISSED_TACTIC -> "Stockfish's best move was a capture, check or promotion, but a different move was played and the advantage was lost."
                    + inGames;
            case ALLOWED_MATE -> "After your move Stockfish found a forced mate for your opponent that did not exist before."
                    + inGames;
            case MISSED_MATE -> "You had a forced mate according to Stockfish and played a move that lost it." + inGames;
            case QUIET_ERROR -> "Mistakes or blunders with no immediate tactical cause detected by the rules: usually plans, piece placement or pawn structure."
                    + inGames;
        };
    }

    static String singular(PieceType pt) {
        return pt.name().toLowerCase(Locale.ROOT);
    }

    static String plural(PieceType pt) {
        return singular(pt) + "s";
    }

    private static int distinctGames(List<Row> rows) {
        return (int) rows.stream().map(Row::gameId).distinct().count();
    }

    private static double impact(List<Row> rows) {
        return rows.stream().collect(Collectors.summingDouble(Row::winLoss));
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
