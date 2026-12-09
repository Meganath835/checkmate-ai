package com.checkmateai.game;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.checkmateai.game.pgn.GameReplayer;
import com.checkmateai.game.pgn.PgnParser;

class GameMetadataTest {

    @Test
    void parsesDatesEloAndTimeControlsDefensively() {
        assertThat(GameMetadata.parseDate("2026.03.15")).isEqualTo(LocalDate.of(2026, 3, 15));
        assertThat(GameMetadata.parseDate("2026.??.??")).isNull();
        assertThat(GameMetadata.parseDate("2026.02.30")).isNull();
        assertThat(GameMetadata.parseElo("1500")).isEqualTo(1500);
        assertThat(GameMetadata.parseElo("abc")).isNull();
        assertThat(GameMetadata.parseTimeControl("180+2")).containsExactly(180, 2);
        assertThat(GameMetadata.parseTimeControl("600")).containsExactly(600, 0);
        assertThat(GameMetadata.parseTimeControl("40/7200:3600")).containsExactly(7200, 0);
        assertThat(GameMetadata.parseTimeControl(null)).isNull();
    }

    @Test
    void resolvesPlayerColorCaseInsensitivelyAndRefusesToGuess() {
        List<String> me = List.of("Magnus");
        assertThat(GameMetadata.resolveColor("magnus", "bob", me)).isEqualTo("WHITE");
        assertThat(GameMetadata.resolveColor("bob", "MAGNUS", me)).isEqualTo("BLACK");
        assertThat(GameMetadata.resolveColor("bob", "carol", me)).isNull();
        assertThat(GameMetadata.resolveColor("magnus", "magnus", me)).isNull();
    }

    @Test
    void dedupHashIgnoresCaseAndDiffersByMoves() {
        var moves1 = GameReplayer.replay(PgnParser.parse("1. e4 e5 *").get(0));
        var moves2 = GameReplayer.replay(PgnParser.parse("1. d4 d5 *").get(0));
        String a = GameMetadata.dedupHash("Alice", "Bob", "2026.01.01", "*", moves1);
        String b = GameMetadata.dedupHash("alice", "BOB", "2026.01.01", "*", moves1);
        String c = GameMetadata.dedupHash("alice", "bob", "2026.01.01", "*", moves2);
        assertThat(a).isEqualTo(b).hasSize(64);
        assertThat(a).isNotEqualTo(c);
    }
}
