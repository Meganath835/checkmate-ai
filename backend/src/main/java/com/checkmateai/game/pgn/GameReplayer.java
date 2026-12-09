package com.checkmateai.game.pgn;

import java.util.ArrayList;
import java.util.List;

import com.checkmateai.chess.SanCodec;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;

/** Replays a tokenised game move by move, validating legality and recording FENs. */
public final class GameReplayer {

    public static final String START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    private GameReplayer() {
    }

    public record ReplayedMove(int ply, String san, String uci, String fenBefore, String fenAfter, Long clockMs) {
    }

    public static List<ReplayedMove> replay(PgnGame game) {
        String variant = game.header("Variant");
        if (variant != null && !variant.equalsIgnoreCase("Standard") && !variant.equalsIgnoreCase("From Position")) {
            throw new IllegalArgumentException("Unsupported variant: " + variant + " (standard chess only)");
        }
        String startFen = game.header("FEN") != null ? game.header("FEN") : START_FEN;
        Board board = new Board();
        try {
            board.loadFromFen(startFen);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid FEN header: " + startFen);
        }
        if (game.moves().isEmpty()) {
            throw new IllegalArgumentException("Game contains no moves");
        }
        List<ReplayedMove> out = new ArrayList<>(game.moves().size());
        int ply = 0;
        for (PgnGame.PgnMove pm : game.moves()) {
            ply++;
            Move move;
            try {
                move = SanCodec.parseSan(board, pm.san());
            } catch (IllegalArgumentException e) {
                int moveNo = (ply + 1) / 2;
                throw new IllegalArgumentException("Move " + moveNo + (ply % 2 == 1 ? ". " : "... ") + pm.san()
                        + " is not legal in this position");
            }
            String fenBefore = board.getFen();
            String san = SanCodec.toSan(board, move);
            board.doMove(move);
            out.add(new ReplayedMove(ply, san, SanCodec.toUci(move), fenBefore, board.getFen(), pm.clockMs()));
        }
        return out;
    }
}
