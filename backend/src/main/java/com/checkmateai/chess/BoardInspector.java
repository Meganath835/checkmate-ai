package com.checkmateai.chess;

import java.util.List;
import java.util.Optional;

import com.github.bhlangonijr.chesslib.Bitboard;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;

/**
 * Static, rule-based board inspection used by the Player Intelligence Engine.
 * These are deliberately simple and documented heuristics, not an evaluation:
 * all evaluations come from Stockfish.
 */
public final class BoardInspector {

    private BoardInspector() {
    }

    public static int value(PieceType type) {
        return switch (type) {
            case PAWN -> 1;
            case KNIGHT, BISHOP -> 3;
            case ROOK -> 5;
            case QUEEN -> 9;
            default -> 0;
        };
    }

    /** Sum of knight/bishop/rook/queen values for both sides. 62 in the starting position. */
    public static int nonPawnMaterial(Board board) {
        int total = 0;
        for (Square sq : Bitboard.bbToSquareList(board.getBitboard())) {
            PieceType t = board.getPiece(sq).getPieceType();
            if (t != PieceType.PAWN && t != PieceType.KING) {
                total += value(t);
            }
        }
        return total;
    }

    public static int queenCount(Board board) {
        return board.getPieceLocation(Piece.WHITE_QUEEN).size() + board.getPieceLocation(Piece.BLACK_QUEEN).size();
    }

    /**
     * A piece is "en prise" when the opponent attacks it and it is either
     * undefended or attacked by a cheaper piece. Pins and deeper exchanges are
     * not considered (documented limitation).
     */
    public static boolean isEnPrise(Board board, Square square) {
        Piece piece = board.getPiece(square);
        if (piece == Piece.NONE || piece.getPieceType() == PieceType.KING) {
            return false;
        }
        Side owner = piece.getPieceSide();
        Side opponent = owner.flip();
        long attackers = board.squareAttackedBy(square, opponent);
        if (attackers == 0L) {
            return false;
        }
        long defenders = board.squareAttackedBy(square, owner);
        int cheapestAttacker = Integer.MAX_VALUE;
        boolean onlyKingAttacks = true;
        for (Square a : Bitboard.bbToSquareList(attackers)) {
            PieceType t = board.getPiece(a).getPieceType();
            if (t != PieceType.KING) {
                onlyKingAttacks = false;
                cheapestAttacker = Math.min(cheapestAttacker, value(t));
            }
        }
        if (defenders == 0L) {
            return true;
        }
        if (onlyKingAttacks) {
            return false;
        }
        return cheapestAttacker < value(piece.getPieceType());
    }

    /** The most valuable non-pawn, non-king piece of {@code side} that is currently en prise. */
    public static Optional<PieceType> mostValuableEnPrise(Board board, Side side) {
        PieceType best = null;
        for (Square sq : Bitboard.bbToSquareList(board.getBitboard(side))) {
            PieceType t = board.getPiece(sq).getPieceType();
            if (t == PieceType.PAWN || t == PieceType.KING) {
                continue;
            }
            if (isEnPrise(board, sq) && (best == null || value(t) > value(best))) {
                best = t;
            }
        }
        return Optional.ofNullable(best);
    }

    public static List<Square> occupied(Board board, Side side) {
        return Bitboard.bbToSquareList(board.getBitboard(side));
    }

    public static Board fromFen(String fen) {
        Board b = new Board();
        b.loadFromFen(fen);
        return b;
    }
}
