package com.checkmateai.engine;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.chess.BoardInspector;
import com.checkmateai.common.error.ApiException;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;

@RestController
@RequestMapping("/api/engine")
public class EngineController {

    /** Quick enough to follow a player exploring a position move by move (well under a second). */
    static final int EVAL_DEPTH = 14;

    public record EvaluateRequest(String fen) {
    }

    /**
     * Evaluation of one position from White's point of view. {@code mate} 0 means the side to move
     * is already checkmated; then the sign of {@code cp} says who won (+1 White, -1 Black).
     */
    public record Evaluation(Integer cp, Integer mate, String bestMove, int depth) {
    }

    private final ChessEngine engine;

    public EngineController(ChessEngine engine) {
        this.engine = engine;
    }

    @GetMapping("/status")
    public ChessEngine.EngineStatus status() {
        return engine.status();
    }

    /** Evaluates any legal position, e.g. one the player reached while exploring a puzzle. */
    @PostMapping("/evaluate")
    public Evaluation evaluate(@RequestBody EvaluateRequest request) {
        Board board = legalBoard(request == null ? null : request.fen());
        int sign = board.getSideToMove() == Side.WHITE ? 1 : -1;
        if (board.isMated()) {
            return new Evaluation(-sign, 0, null, 0);
        }
        if (board.isStaleMate() || board.isInsufficientMaterial()) {
            return new Evaluation(0, null, null, 0);
        }
        EngineResult result;
        try {
            result = engine.analyse(board.getFen(), EVAL_DEPTH, 1);
        } catch (EngineException e) {
            throw ApiException.unavailable("ENGINE_UNAVAILABLE", e.getMessage());
        }
        EngineResult.Line best = result.best();
        if (best == null) {
            return new Evaluation(0, null, null, 0);
        }
        return new Evaluation(best.cp() == null ? null : best.cp() * sign, best.mate() == null ? null : best.mate() * sign,
                best.firstMove(), best.depth());
    }

    /** Rejects FENs that Stockfish could misbehave on: unparsable, missing kings, or the side not to move in check. */
    static Board legalBoard(String fen) {
        if (fen == null || fen.isBlank() || fen.length() > 100) {
            throw ApiException.badRequest("INVALID_FEN", "A FEN is required");
        }
        Board board;
        try {
            board = BoardInspector.fromFen(fen.trim());
        } catch (RuntimeException e) {
            throw ApiException.badRequest("INVALID_FEN", "Not a valid FEN");
        }
        if (board.getPieceLocation(Piece.WHITE_KING).size() != 1 || board.getPieceLocation(Piece.BLACK_KING).size() != 1) {
            throw ApiException.badRequest("INVALID_FEN", "Each side needs exactly one king");
        }
        Side waiting = board.getSideToMove().flip();
        Square waitingKing = board.getKingSquare(waiting);
        if (board.squareAttackedBy(waitingKing, board.getSideToMove()) != 0L) {
            throw ApiException.badRequest("INVALID_FEN", "The side not to move is in check");
        }
        return board;
    }
}
