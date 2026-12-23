package com.checkmateai.scoresheet;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.checkmateai.scoresheet.MoveCorrector.Checked;
import com.checkmateai.scoresheet.MoveCorrector.ReadPly;
import com.checkmateai.scoresheet.MoveCorrector.Result;
import com.checkmateai.scoresheet.MoveCorrector.Status;

class MoveCorrectorTest {

    static List<ReadPly> read(String... moves) {
        return Arrays.stream(moves).map(m -> new ReadPly(m, false)).toList();
    }

    static List<Status> statuses(Result r) {
        return r.moves().stream().map(Checked::status).toList();
    }

    @Test
    void cleanGameIsAllOkAndProducesMovetext() {
        Result r = MoveCorrector.correct(read("e4", "e5", "Nf3", "Nc6", "Bb5", "a6", "Ba4", "Nf6", "0-0", "Be7"));

        assertThat(statuses(r)).containsOnly(Status.OK);
        assertThat(r.complete()).isTrue();
        assertThat(r.movetext()).isEqualTo("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Ba4 Nf6 5. O-O Be7");
        assertThat(r.moves().get(8).san()).isEqualTo("O-O");
        assertThat(r.moves().get(8).uci()).isEqualTo("e1g1");
    }

    @Test
    void lookAlikeCharacterIsCorrectedToTheOnlyLegalMove() {
        // "b" for "6": Nf6 is the only legal move that looks like "Nfb".
        Result r = MoveCorrector.correct(read("e4", "Nfb"));

        Checked c = r.moves().get(1);
        assertThat(c.status()).isEqualTo(Status.CORRECTED);
        assertThat(c.san()).isEqualTo("Nf6");
        assertThat(c.read()).isEqualTo("Nfb");
        assertThat(c.note()).contains("corrected to Nf6");
        assertThat(r.complete()).isTrue();
    }

    @Test
    void lowercasePieceLetterIsCorrected() {
        Result r = MoveCorrector.correct(read("e4", "e5", "nf3"));

        assertThat(r.moves().get(2).status()).isEqualTo(Status.CORRECTED);
        assertThat(r.moves().get(2).san()).isEqualTo("Nf3");
    }

    @Test
    void longAlgebraicAndCastlingVariantsAreAccepted() {
        Result r = MoveCorrector.correct(read("e2-e4", "e7-e5", "Ng1-f3", "Nb8-c6", "Bf1-c4", "Bf8-c5", "o-o"));

        assertThat(statuses(r)).containsOnly(Status.OK);
        assertThat(r.movetext()).isEqualTo("1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 4. O-O");
    }

    @Test
    void underspecifiedMoveOfferedBothPieces() {
        // Both knights (b1 and f3) can go to d2.
        Result r = MoveCorrector.correct(read("d4", "d5", "Nf3", "Nf6", "Nd2"));

        Checked c = r.moves().get(4);
        assertThat(c.status()).isEqualTo(Status.UNCLEAR);
        assertThat(c.candidates()).containsExactlyInAnyOrder("Nbd2", "Nfd2");
        assertThat(c.san()).isIn("Nbd2", "Nfd2");
        assertThat(r.complete()).isFalse();
    }

    @Test
    void readerUncertaintyIsShownEvenWhenTheMoveIsLegal() {
        Result r = MoveCorrector.correct(List.of(new ReadPly("e4", false), new ReadPly("c5", true)));

        Checked c = r.moves().get(1);
        assertThat(c.status()).isEqualTo(Status.UNCLEAR);
        assertThat(c.san()).isEqualTo("c5");
        assertThat(c.candidates()).first().isEqualTo("c5");
    }

    @Test
    void misreadSquareIsCorrectedWhenOnlyOneMoveFits() {
        // The queen cannot reach h8, and Qh5 is the only legal queen move that looks like it.
        Result r = MoveCorrector.correct(read("e4", "e5", "Qxh8"));

        assertThat(r.moves().get(2).status()).isEqualTo(Status.CORRECTED);
        assertThat(r.moves().get(2).san()).isEqualTo("Qh5");
    }

    @Test
    void unresolvableMoveStopsCheckingAndLaterMovesAreUnchecked() {
        Result r = MoveCorrector.correct(read("e4", "e5", "zzzz", "Nc6", "Bc4"));

        assertThat(statuses(r)).containsExactly(Status.OK, Status.OK, Status.UNCLEAR, Status.UNCHECKED, Status.UNCHECKED);
        Checked bad = r.moves().get(2);
        assertThat(bad.san()).isNull();
        assertThat(bad.candidates()).isNotEmpty().hasSizeLessThanOrEqualTo(3);
        assertThat(bad.note()).contains("no legal move looks like it");
        assertThat(r.movetext()).isEqualTo("1. e4 e5");
        assertThat(r.ok()).isEqualTo(2);
        assertThat(r.unclear()).isEqualTo(1);
        assertThat(r.unchecked()).isEqualTo(2);
    }

    @Test
    void blankCellInTheMiddleIsUnclearButTrailingBlanksAreDropped() {
        Result r = MoveCorrector.correct(read("e4", "", "Nf3", "", ""));

        assertThat(r.moves()).hasSize(3);
        assertThat(r.moves().get(1).status()).isEqualTo(Status.UNCLEAR);
        assertThat(r.moves().get(1).note()).isEqualTo("Nothing was read for this move.");
    }

    @Test
    void movesAfterCheckmateAreFlagged() {
        Result r = MoveCorrector.correct(read("f3", "e5", "g4", "Qh4", "a3"));

        assertThat(r.moves().get(3).san()).isEqualTo("Qh4#");
        assertThat(r.moves().get(4).status()).isEqualTo(Status.UNCHECKED);
        assertThat(r.moves().get(4).note()).contains("checkmate");
    }

    @Test
    void commonHandwritingOcrMisreadsAreCorrected() {
        // From a real OCR run: handwritten "5" read as "s", "x" read as "a", "(ep)" read as "(eo)!".
        Result r = MoveCorrector.correct(read("e4", "es", "Nf3", "Nc6", "Bb5", "Nf6", "Nc3", "Bc5", "0-0", "ds", "exds", "Nads"));

        assertThat(r.moves().get(1).san()).isEqualTo("e5");
        assertThat(r.moves().get(1).status()).isEqualTo(Status.CORRECTED);
        assertThat(r.moves().get(10).san()).isEqualTo("exd5");
        assertThat(r.moves().get(11).san()).isEqualTo("Nxd5");
        assertThat(r.moves().get(11).status()).isEqualTo(Status.CORRECTED);

        Result ep = MoveCorrector.correct(read("e4", "Nf6", "e5", "d5", "exd6(eo)!"));
        assertThat(ep.moves().get(4).san()).isEqualTo("exd6");
        assertThat(ep.moves().get(4).status()).isEqualTo(Status.OK);
    }

    @Test
    void correctionThatHasToInventAMissingCharacterIsNotAutomatic() {
        // From a simulated phone photo: "Nc6" read as "Ne". Ne7 is one inserted character away, but
        // inventing a character is a guess, so the player must confirm (and Nc6 must be offered).
        Result r = MoveCorrector.correct(read("e4", "e5", "Nf3", "Ne"));

        Checked c = r.moves().get(3);
        assertThat(c.status()).isEqualTo(Status.UNCLEAR);
        assertThat(c.candidates()).contains("Nc6");
    }

    @Test
    void moveWrittenWithoutNeededDisambiguationIsNotTurnedIntoAnotherMove() {
        // From a typed test sheet: "Nbd2" read as "ND2" with knights on b1 and f3. Nh2 must not be
        // picked automatically; both knights to d2 are offered instead.
        Result r = MoveCorrector.correct(read("e4", "e5", "Nf3", "Nc6", "d3", "d6", "ND2"));

        Checked c = r.moves().get(6);
        assertThat(c.status()).isEqualTo(Status.UNCLEAR);
        assertThat(c.san()).isIn("Nbd2", "Nfd2");
        assertThat(c.candidates()).contains("Nbd2", "Nfd2");
    }

    @Test
    void distanceTreatsLookAlikesAsCheaper() {
        assertThat(MoveCorrector.distance("Nf6", "Nf6")).isZero();
        assertThat(MoveCorrector.distance("Nfb", "Nf6")).isEqualTo(0.5);
        assertThat(MoveCorrector.distance("Nf5", "Nf6")).isEqualTo(1.0);
        assertThat(MoveCorrector.distance("Nfd2", "Nd2")).isEqualTo(1.0);
        assertThat(MoveCorrector.clean(" 0-0-0+ ")).isEqualTo("O-O-O");
        assertThat(MoveCorrector.clean("N×f3!")).isEqualTo("Nxf3");
    }
}
