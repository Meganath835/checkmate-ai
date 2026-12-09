package com.checkmateai.game.pgn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class PgnParserTest {

    private static final String TWO_GAMES = """
            [Event "Club \\"Open\\""]
            [White "alice"]
            [Black "bob"]
            [Result "1-0"]
            [Date "2026.03.15"]

            1. e4 {opening comment} e5 $1 2. Nf3 (2. Bc4 Nf6) Nc6!? 3. Bb5 a6 1-0

            [White "carol"]
            [Black "alice"]
            [Result "0-1"]

            1.d4 {[%clk 0:02:58]} 1...d5 {[%clk 0:02:57.5]} 2.c4 dxc4 0-1
            """;

    @Test
    void splitsMultipleGamesAndSkipsCommentsVariationsAndNags() {
        List<PgnGame> games = PgnParser.parse(TWO_GAMES);
        assertThat(games).hasSize(2);

        PgnGame first = games.get(0);
        assertThat(first.header("White")).isEqualTo("alice");
        assertThat(first.header("Event")).isEqualTo("Club \"Open\"");
        assertThat(first.result()).isEqualTo("1-0");
        assertThat(first.moves()).extracting(PgnGame.PgnMove::san)
                .containsExactly("e4", "e5", "Nf3", "Nc6", "Bb5", "a6");

        PgnGame second = games.get(1);
        assertThat(second.moves()).extracting(PgnGame.PgnMove::san).containsExactly("d4", "d5", "c4", "dxc4");
        assertThat(second.result()).isEqualTo("0-1");
    }

    @Test
    void attachesClockCommentsToThePrecedingMove() {
        PgnGame g = PgnParser.parse(TWO_GAMES).get(1);
        assertThat(g.moves().get(0).clockMs()).isEqualTo(178_000L);
        assertThat(g.moves().get(1).clockMs()).isEqualTo(177_500L);
        assertThat(g.moves().get(2).clockMs()).isNull();
    }

    @Test
    void missingResultFallsBackToHeaderOrStar() {
        List<PgnGame> games = PgnParser.parse("[Result \"1/2-1/2\"]\n\n1. e4 e5");
        assertThat(games.get(0).result()).isEqualTo("1/2-1/2");
        assertThat(PgnParser.parse("1. e4 e5").get(0).result()).isEqualTo("*");
    }

    @Test
    void placeholderHeaderValuesAreTreatedAsMissing() {
        PgnGame g = PgnParser.parse("[White \"?\"]\n[WhiteElo \"-\"]\n\n1. e4 *").get(0);
        assertThat(g.header("White")).isNull();
        assertThat(g.header("WhiteElo")).isNull();
    }

    @Test
    void replayProducesUciAndFensAndRejectsIllegalMoves() {
        PgnGame g = PgnParser.parse(TWO_GAMES).get(0);
        List<GameReplayer.ReplayedMove> moves = GameReplayer.replay(g);
        assertThat(moves).hasSize(6);
        assertThat(moves.get(0).uci()).isEqualTo("e2e4");
        assertThat(moves.get(0).fenBefore()).isEqualTo(GameReplayer.START_FEN);
        assertThat(moves.get(4).san()).isEqualTo("Bb5");

        PgnGame illegal = PgnParser.parse("1. e4 e5 2. Ke2 Ke7 3. Qh8 *").get(0);
        assertThatThrownBy(() -> GameReplayer.replay(illegal))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Move 3. Qh8 is not legal");
    }

    @Test
    void supportsCastlingPromotionAndEnPassantAndLenientNotation() {
        String pgn = "[FEN \"4k3/1P6/8/3pP3/8/8/8/R3K2R w KQ d6 0 1\"]\n\n1. exd6 e.p. Kd7 2. b8=Q Ke6 3. 0-0-0 *";
        List<GameReplayer.ReplayedMove> moves = GameReplayer.replay(PgnParser.parse(pgn).get(0));
        assertThat(moves).extracting(GameReplayer.ReplayedMove::uci)
                .containsExactly("e5d6", "e8d7", "b7b8q", "d7e6", "e1c1");
        assertThat(moves.get(2).san()).isEqualTo("b8=Q");
        assertThat(moves.get(4).san()).isEqualTo("O-O-O");
    }

    @Test
    void rejectsVariantsAndEmptyGames() {
        assertThatThrownBy(() -> GameReplayer.replay(PgnParser.parse("[Variant \"Chess960\"]\n\n1. e4 *").get(0)))
                .hasMessageContaining("Unsupported variant");
        assertThatThrownBy(() -> GameReplayer.replay(PgnParser.parse("[White \"x\"]\n\n*").get(0)))
                .hasMessageContaining("no moves");
    }
}
