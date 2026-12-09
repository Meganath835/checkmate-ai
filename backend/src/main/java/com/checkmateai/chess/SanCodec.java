package com.checkmateai.chess;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;

/**
 * Converts between Standard Algebraic Notation, UCI and chesslib moves.
 * All parsing is done against the position's legal move list, so a returned
 * move is always legal.
 */
public final class SanCodec {

    private static final Pattern SAN = Pattern.compile("^([NBRQK])?([a-h])?([1-8])?(x)?([a-h][1-8])(?:=?([NBRQ]))?$");

    private SanCodec() {
    }

    /** Parses a SAN token in the given position. Lenient about check marks, annotations and "0-0". */
    public static Move parseSan(Board board, String rawSan) {
        String san = normalize(rawSan);
        List<Move> legal = board.legalMoves();

        if (san.equals("O-O") || san.equals("O-O-O")) {
            boolean kingside = san.equals("O-O");
            for (Move m : legal) {
                Piece p = board.getPiece(m.getFrom());
                if (p.getPieceType() == PieceType.KING && fileDistance(m) == 2
                        && (m.getTo().getFile().ordinal() > m.getFrom().getFile().ordinal()) == kingside) {
                    return m;
                }
            }
            throw new IllegalArgumentException("Illegal castling move: " + rawSan);
        }

        Matcher matcher = SAN.matcher(san);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Unrecognised move notation: " + rawSan);
        }
        PieceType type = matcher.group(1) == null ? PieceType.PAWN : PieceType.fromSanSymbol(matcher.group(1));
        String fromFile = matcher.group(2);
        String fromRank = matcher.group(3);
        Square to = Square.fromValue(matcher.group(5).toUpperCase(Locale.ROOT));
        PieceType promotion = matcher.group(6) == null ? null : PieceType.fromSanSymbol(matcher.group(6));

        Move found = null;
        for (Move m : legal) {
            if (m.getTo() != to) {
                continue;
            }
            Piece moving = board.getPiece(m.getFrom());
            if (moving.getPieceType() != type) {
                continue;
            }
            String sq = m.getFrom().value().toLowerCase(Locale.ROOT);
            if (fromFile != null && sq.charAt(0) != fromFile.charAt(0)) {
                continue;
            }
            if (fromRank != null && sq.charAt(1) != fromRank.charAt(0)) {
                continue;
            }
            PieceType movePromo = m.getPromotion() == Piece.NONE ? null : m.getPromotion().getPieceType();
            if (movePromo != promotion) {
                continue;
            }
            if (found != null) {
                throw new IllegalArgumentException("Ambiguous move: " + rawSan);
            }
            found = m;
        }
        if (found == null) {
            throw new IllegalArgumentException("Illegal move: " + rawSan);
        }
        return found;
    }

    /** Finds the legal move matching a UCI string (e.g. "e7e8q"), or throws. */
    public static Move parseUci(Board board, String uci) {
        String target = uci.toLowerCase(Locale.ROOT);
        for (Move m : board.legalMoves()) {
            if (toUci(m).equals(target)) {
                return m;
            }
        }
        throw new IllegalArgumentException("Illegal UCI move " + uci + " in " + board.getFen());
    }

    public static String toUci(Move move) {
        String s = move.getFrom().value().toLowerCase(Locale.ROOT) + move.getTo().value().toLowerCase(Locale.ROOT);
        if (move.getPromotion() != null && move.getPromotion() != Piece.NONE) {
            s += move.getPromotion().getPieceType().getSanSymbol().toLowerCase(Locale.ROOT);
        }
        return s;
    }

    /** Produces canonical SAN (with +/#) for a legal move. Does not modify {@code board}. */
    public static String toSan(Board board, Move move) {
        Piece piece = board.getPiece(move.getFrom());
        PieceType type = piece.getPieceType();
        String to = move.getTo().value().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();

        if (type == PieceType.KING && fileDistance(move) == 2) {
            sb.append(move.getTo().getFile().ordinal() > move.getFrom().getFile().ordinal() ? "O-O" : "O-O-O");
        } else if (type == PieceType.PAWN) {
            boolean capture = move.getFrom().getFile() != move.getTo().getFile();
            if (capture) {
                sb.append(move.getFrom().value().toLowerCase(Locale.ROOT).charAt(0)).append('x');
            }
            sb.append(to);
            if (move.getPromotion() != null && move.getPromotion() != Piece.NONE) {
                sb.append('=').append(move.getPromotion().getPieceType().getSanSymbol());
            }
        } else {
            sb.append(type.getSanSymbol());
            sb.append(disambiguation(board, move, type));
            if (board.getPiece(move.getTo()) != Piece.NONE) {
                sb.append('x');
            }
            sb.append(to);
        }

        Board after = board.clone();
        after.doMove(move);
        if (after.isMated()) {
            sb.append('#');
        } else if (after.isKingAttacked()) {
            sb.append('+');
        }
        return sb.toString();
    }

    /** Converts a UCI line to SAN starting from {@code fen}. Stops at the first illegal move. */
    public static List<String> uciLineToSan(String fen, List<String> uciMoves, int maxMoves) {
        Board board = new Board();
        board.loadFromFen(fen);
        List<String> san = new ArrayList<>();
        for (String uci : uciMoves) {
            if (san.size() >= maxMoves) {
                break;
            }
            Move m;
            try {
                m = parseUci(board, uci);
            } catch (IllegalArgumentException e) {
                break;
            }
            san.add(toSan(board, m));
            board.doMove(m);
        }
        return san;
    }

    public static String uciToSan(String fen, String uci) {
        List<String> line = uciLineToSan(fen, List.of(uci), 1);
        return line.isEmpty() ? uci : line.get(0);
    }

    public static boolean isCapture(Board board, Move move) {
        if (board.getPiece(move.getTo()) != Piece.NONE) {
            return true;
        }
        Piece p = board.getPiece(move.getFrom());
        return p.getPieceType() == PieceType.PAWN && move.getFrom().getFile() != move.getTo().getFile();
    }

    public static boolean givesCheck(Board board, Move move) {
        Board after = board.clone();
        after.doMove(move);
        return after.isKingAttacked();
    }

    private static String disambiguation(Board board, Move move, PieceType type) {
        boolean sameFile = false;
        boolean sameRank = false;
        boolean other = false;
        for (Move m : board.legalMoves()) {
            if (m.getTo() != move.getTo() || m.getFrom() == move.getFrom()) {
                continue;
            }
            if (board.getPiece(m.getFrom()).getPieceType() != type) {
                continue;
            }
            other = true;
            if (m.getFrom().getFile() == move.getFrom().getFile()) {
                sameFile = true;
            }
            if (m.getFrom().getRank() == move.getFrom().getRank()) {
                sameRank = true;
            }
        }
        String from = move.getFrom().value().toLowerCase(Locale.ROOT);
        if (!other) {
            return "";
        }
        if (!sameFile) {
            return from.substring(0, 1);
        }
        if (!sameRank) {
            return from.substring(1, 2);
        }
        return from;
    }

    private static int fileDistance(Move m) {
        return Math.abs(m.getTo().getFile().ordinal() - m.getFrom().getFile().ordinal());
    }

    static String normalize(String raw) {
        String s = raw.trim().replace("e.p.", "").replaceAll("[+#!?]+$", "");
        s = s.replace('0', 'O');
        if (s.length() > 2 && s.charAt(0) == 'P' && Character.isLowerCase(s.charAt(1))) {
            s = s.substring(1);
        }
        return s;
    }
}
