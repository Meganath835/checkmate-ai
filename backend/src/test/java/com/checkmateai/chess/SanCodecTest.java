package com.checkmateai.chess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;

class SanCodecTest {

    @Test
    void generatesDisambiguationChecksAndMate() {
        // Knights on b1 and f3 can both reach d2
        Board b = BoardInspector.fromFen("4k3/8/8/8/8/5N2/8/1N2K3 w - - 0 1");
        Move m = SanCodec.parseUci(b, "b1d2");
        assertThat(SanCodec.toSan(b, m)).isEqualTo("Nbd2");

        Board mate = BoardInspector.fromFen("6k1/5ppp/8/8/8/8/8/R5K1 w - - 0 1");
        assertThat(SanCodec.toSan(mate, SanCodec.parseUci(mate, "a1a8"))).isEqualTo("Ra8#");

        Board check = BoardInspector.fromFen("4k3/8/8/8/8/8/8/R3K3 w - - 0 1");
        assertThat(SanCodec.toSan(check, SanCodec.parseUci(check, "a1a8"))).isEqualTo("Ra8+");
    }

    @Test
    void parsesSanRoundTripAndRejectsAmbiguity() {
        Board b = BoardInspector.fromFen("4k3/8/8/8/8/5N2/8/1N2K3 w - - 0 1");
        assertThatThrownBy(() -> SanCodec.parseSan(b, "Nd2")).hasMessageContaining("Ambiguous");
        assertThat(SanCodec.toUci(SanCodec.parseSan(b, "Nfd2"))).isEqualTo("f3d2");
        assertThat(SanCodec.toUci(SanCodec.parseSan(b, "Nbd2+!?"))).isEqualTo("b1d2");
    }

    @Test
    void convertsUciLinesToSanAndStopsAtIllegalMoves() {
        List<String> san = SanCodec.uciLineToSan(
                "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                List.of("e2e4", "e7e5", "g1f3", "e1e8"), 10);
        assertThat(san).containsExactly("e4", "e5", "Nf3");
    }
}
