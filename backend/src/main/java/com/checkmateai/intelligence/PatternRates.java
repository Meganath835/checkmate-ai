package com.checkmateai.intelligence;

import java.util.List;

import com.checkmateai.chess.GamePhase;
import com.github.bhlangonijr.chesslib.PieceType;

/**
 * Counts occurrences and opportunities of a pattern code over any subset of
 * feature rows, using the same definitions as {@link PatternDetector}. Used to
 * compare earlier and recent games fairly when volumes differ.
 */
public final class PatternRates {

    private PatternRates() {
    }

    public record Count(int occurrences, int opportunities, int games) {
        public Double rate() {
            return opportunities == 0 ? null : Math.round(10000.0 * occurrences / opportunities) / 100.0;
        }
    }

    public static Count count(String code, List<PatternDetector.Row> rows) {
        String[] parts = code.split(":");
        String head = parts[0];
        String arg = parts.length > 1 ? parts[1] : null;
        List<PatternDetector.Row> opportunities;
        List<PatternDetector.Row> occurrences;
        switch (head) {
            case "PHASE" -> {
                opportunities = rows.stream().filter(r -> r.phase() == GamePhase.valueOf(arg)).toList();
                occurrences = opportunities.stream().filter(PatternDetector.Row::error).toList();
            }
            case "PIECE" -> {
                opportunities = rows.stream().filter(r -> r.piece() == PieceType.valueOf(arg)).toList();
                occurrences = opportunities.stream().filter(PatternDetector.Row::error).toList();
            }
            case "TIME_PRESSURE" -> {
                opportunities = rows.stream().filter(r -> Boolean.TRUE.equals(r.timePressure())).toList();
                occurrences = opportunities.stream().filter(PatternDetector.Row::error).toList();
            }
            default -> {
                WeaknessTag tag = WeaknessTag.valueOf(head);
                PieceType piece = arg == null ? null : PieceType.valueOf(arg);
                if (tag == WeaknessTag.OVERLOOKED_THREAT) {
                    opportunities = rows.stream().filter(r -> r.facedThreatPiece() != null
                            && (piece == null || r.facedThreatPiece() == piece)).toList();
                } else {
                    opportunities = rows;
                }
                occurrences = rows.stream().filter(r -> r.tags().contains(tag)
                        && (piece == null || r.threatPiece() == piece)).toList();
            }
        }
        int games = (int) occurrences.stream().map(PatternDetector.Row::gameId).distinct().count();
        return new Count(occurrences.size(), opportunities.size(), games);
    }
}
