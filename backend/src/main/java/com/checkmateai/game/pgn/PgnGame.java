package com.checkmateai.game.pgn;

import java.util.List;
import java.util.Map;

/** A tokenised PGN game: headers, main-line SAN moves (with optional clock) and the result. */
public record PgnGame(Map<String, String> headers, List<PgnMove> moves, String result) {

    public record PgnMove(String san, Long clockMs) {
    }

    public String header(String name) {
        String v = headers.get(name);
        if (v == null || v.isBlank() || v.equals("?") || v.equals("-")) {
            return null;
        }
        return v;
    }
}
