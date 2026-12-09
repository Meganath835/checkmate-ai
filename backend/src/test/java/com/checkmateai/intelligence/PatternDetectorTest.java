package com.checkmateai.intelligence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.checkmateai.chess.GamePhase;
import com.github.bhlangonijr.chesslib.PieceType;

class PatternDetectorTest {

    private long nextId = 1;

    private PatternDetector.Row row(long game, GamePhase phase, PieceType piece, boolean error, Set<WeaknessTag> tags,
                                    PieceType threat, PieceType faced, Boolean pressure) {
        return new PatternDetector.Row(nextId++, game, game, (int) nextId, phase, piece, error, error ? 20 : 0, tags,
                threat, faced, pressure);
    }

    private PatternDetector.Row quiet(long game) {
        return row(game, GamePhase.MIDDLEGAME, PieceType.PAWN, false, EnumSet.noneOf(WeaknessTag.class), null, null, null);
    }

    private PatternDetector.Row overlooked(long game, PieceType piece) {
        return row(game, GamePhase.MIDDLEGAME, PieceType.PAWN, true, EnumSet.of(WeaknessTag.OVERLOOKED_THREAT),
                piece, piece, null);
    }

    /** Adds filler moves so each game has a realistic number of opportunities. */
    private List<PatternDetector.Row> withFiller(List<PatternDetector.Row> rows, int games) {
        List<PatternDetector.Row> all = new ArrayList<>(rows);
        for (long g = 1; g <= games; g++) {
            for (int i = 0; i < 20; i++) {
                all.add(quiet(g));
            }
        }
        return all;
    }

    private Optional<PatternDetector.Candidate> find(List<PatternDetector.Candidate> list, String code) {
        return list.stream().filter(c -> c.code().equals(code)).findFirst();
    }

    @Test
    void aSingleIsolatedMistakeIsNeverReported() {
        var result = PatternDetector.detect(withFiller(List.of(overlooked(1, PieceType.KNIGHT)), 5));
        assertThat(find(result, "OVERLOOKED_THREAT")).isEmpty();
    }

    @Test
    void repeatedMistakesInOneGameAreNotARecurringPattern() {
        var rows = List.of(overlooked(1, PieceType.KNIGHT), overlooked(1, PieceType.KNIGHT), overlooked(1, PieceType.KNIGHT));
        assertThat(find(PatternDetector.detect(withFiller(rows, 5)), "OVERLOOKED_THREAT")).isEmpty();
    }

    @Test
    void twoGamesAreEmergingAndThreeGamesAreEstablished() {
        var two = PatternDetector.detect(withFiller(List.of(overlooked(1, PieceType.KNIGHT), overlooked(2, PieceType.KNIGHT)), 5));
        assertThat(find(two, "OVERLOOKED_THREAT")).get()
                .satisfies(c -> {
                    assertThat(c.status()).isEqualTo(PatternDetector.Status.EMERGING);
                    assertThat(c.confidence()).isEqualTo(PatternDetector.Confidence.LOW);
                });

        var three = PatternDetector.detect(withFiller(List.of(overlooked(1, PieceType.KNIGHT),
                overlooked(2, PieceType.KNIGHT), overlooked(3, PieceType.KNIGHT)), 5));
        var knight = find(three, "OVERLOOKED_THREAT:KNIGHT").orElseThrow();
        assertThat(knight.status()).isEqualTo(PatternDetector.Status.ESTABLISHED);
        assertThat(knight.title()).isEqualTo("Overlooking threats against your knights");
        assertThat(knight.distinctGames()).isEqualTo(3);
        assertThat(knight.evidence()).hasSize(3);
        // opportunities are positions where a knight was under attack, not all moves
        assertThat(knight.opportunities()).isEqualTo(3);
    }

    @Test
    void confidenceGrowsWithSupportingGamesAndSampleSize() {
        assertThat(PatternDetector.confidence(PatternDetector.Status.ESTABLISHED, 3, 4)).isEqualTo(PatternDetector.Confidence.LOW);
        assertThat(PatternDetector.confidence(PatternDetector.Status.ESTABLISHED, 4, 6)).isEqualTo(PatternDetector.Confidence.MEDIUM);
        assertThat(PatternDetector.confidence(PatternDetector.Status.ESTABLISHED, 6, 10)).isEqualTo(PatternDetector.Confidence.HIGH);
        assertThat(PatternDetector.confidence(PatternDetector.Status.ESTABLISHED, 6, 8)).isEqualTo(PatternDetector.Confidence.MEDIUM);
    }

    @Test
    void phaseWeaknessRequiresElevatedRateVersusOwnBaseline() {
        List<PatternDetector.Row> rows = new ArrayList<>();
        for (long g = 1; g <= 4; g++) {
            for (int i = 0; i < 10; i++) {
                rows.add(row(g, GamePhase.ENDGAME, PieceType.ROOK, i < 2, EnumSet.noneOf(WeaknessTag.class), null, null, null));
            }
            for (int i = 0; i < 20; i++) {
                rows.add(row(g, GamePhase.MIDDLEGAME, PieceType.KNIGHT, i == 0 && g == 1, EnumSet.noneOf(WeaknessTag.class), null, null, null));
            }
        }
        var result = PatternDetector.detect(rows);
        var endgame = find(result, "PHASE:ENDGAME").orElseThrow();
        assertThat(endgame.rate()).isEqualTo(20.0);
        assertThat(endgame.baselineRate()).isEqualTo(1.25);
        assertThat(find(result, "PHASE:MIDDLEGAME")).isEmpty();
    }

    @Test
    void timePressureOnlyUsesMovesWithClockData() {
        List<PatternDetector.Row> rows = new ArrayList<>();
        for (long g = 1; g <= 4; g++) {
            for (int i = 0; i < 5; i++) {
                rows.add(row(g, GamePhase.ENDGAME, PieceType.PAWN, i < 2, EnumSet.noneOf(WeaknessTag.class), null, null, true));
            }
            for (int i = 0; i < 20; i++) {
                rows.add(row(g, GamePhase.MIDDLEGAME, PieceType.PAWN, false, EnumSet.noneOf(WeaknessTag.class), null, null, false));
            }
        }
        assertThat(find(PatternDetector.detect(rows), "TIME_PRESSURE")).isPresent();

        List<PatternDetector.Row> noClock = rows.stream()
                .map(r -> new PatternDetector.Row(r.featureId(), r.gameId(), r.order(), r.ply(), r.phase(), r.piece(),
                        r.error(), r.winLoss(), r.tags(), r.threatPiece(), r.facedThreatPiece(), null))
                .toList();
        assertThat(find(PatternDetector.detect(noClock), "TIME_PRESSURE")).isEmpty();
    }

    @Test
    void patternRatesUseTheSameDefinitionsForAnySubset() {
        var rows = withFiller(List.of(overlooked(1, PieceType.KNIGHT), overlooked(2, PieceType.BISHOP)), 2);
        PatternRates.Count all = PatternRates.count("OVERLOOKED_THREAT", rows);
        assertThat(all.occurrences()).isEqualTo(2);
        assertThat(all.opportunities()).isEqualTo(2);
        PatternRates.Count knight = PatternRates.count("OVERLOOKED_THREAT:KNIGHT", rows);
        assertThat(knight.occurrences()).isEqualTo(1);
        assertThat(knight.games()).isEqualTo(1);
        assertThat(PatternRates.count("PHASE:MIDDLEGAME", rows).opportunities()).isEqualTo(42);
    }
}
