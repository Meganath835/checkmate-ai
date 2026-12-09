package com.checkmateai.game.opening;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.checkmateai.chess.SanCodec;
import com.github.bhlangonijr.chesslib.Board;

import jakarta.annotation.PostConstruct;

/**
 * Infers opening names from positions using the Lichess chess-openings
 * dataset (CC0), bundled under resources/openings. Positions are matched by
 * the first four FEN fields so transpositions are recognised.
 */
@Component
public class OpeningBook {

    private static final Logger log = LoggerFactory.getLogger(OpeningBook.class);
    private static final int MAX_PLIES_TO_SEARCH = 40;

    public record Opening(String eco, String name) {
    }

    private final Map<String, Opening> byPosition = new HashMap<>();

    @PostConstruct
    void load() {
        for (String file : List.of("a", "b", "c", "d", "e")) {
            try (InputStream in = getClass().getResourceAsStream("/openings/" + file + ".tsv")) {
                if (in == null) {
                    log.warn("Opening file {}.tsv missing; opening inference reduced", file);
                    continue;
                }
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                boolean header = true;
                while ((line = reader.readLine()) != null) {
                    if (header) {
                        header = false;
                        continue;
                    }
                    String[] cols = line.split("\t");
                    if (cols.length < 3) {
                        continue;
                    }
                    String key = finalPositionKey(cols[2]);
                    if (key != null) {
                        byPosition.put(key, new Opening(cols[0], cols[1]));
                    }
                }
            } catch (Exception e) {
                log.warn("Failed to load openings from {}.tsv: {}", file, e.getMessage());
            }
        }
        log.info("Opening book loaded with {} positions", byPosition.size());
    }

    /** Returns the deepest named opening reached by the given sequence of FENs (positions after each ply). */
    public Optional<Opening> identify(List<String> fensAfterEachPly) {
        Opening found = null;
        int limit = Math.min(MAX_PLIES_TO_SEARCH, fensAfterEachPly.size());
        for (int i = 0; i < limit; i++) {
            Opening o = byPosition.get(key(fensAfterEachPly.get(i)));
            if (o != null) {
                found = o;
            }
        }
        return Optional.ofNullable(found);
    }

    public int size() {
        return byPosition.size();
    }

    private static String finalPositionKey(String movetext) {
        Board board = new Board();
        try {
            for (String token : movetext.trim().split("\\s+")) {
                if (token.matches("\\d+\\.+")) {
                    continue;
                }
                board.doMove(SanCodec.parseSan(board, token));
            }
            return key(board.getFen());
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String key(String fen) {
        String[] parts = fen.split(" ");
        return parts.length >= 4 ? parts[0] + " " + parts[1] + " " + parts[2] + " " + parts[3] : fen;
    }
}
