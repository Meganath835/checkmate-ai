package com.checkmateai.analysis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.checkmateai.chess.BoardInspector;
import com.checkmateai.chess.SanCodec;
import com.github.bhlangonijr.chesslib.Bitboard;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Rank;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;

/**
 * Turns stored Stockfish output for an inaccuracy, mistake or blunder into
 * plain-English sentences. Every statement is derived from the board and the
 * engine lines (material won or lost along a line, mates, checks, captures,
 * development); nothing is guessed. Pure: no I/O.
 */
public final class MoveExplainer {

    /** Plies of a line to play out when measuring material; extended while captures continue. */
    private static final int LINE_PLIES = 6;
    private static final int LINE_PLIES_MAX = 10;

    private MoveExplainer() {
    }

    /**
     * @param fenBefore   position before the move
     * @param playedUci   the move played
     * @param bestLine    engine's best line from {@code fenBefore} (UCI)
     * @param replyLine   engine's best line for the opponent after the move (UCI), may be empty
     * @param mateBefore  White-POV mate score before the move, or null
     * @param mateAfter   White-POV mate score after the move, or null
     * @param cpBefore    White-POV centipawns before the move, or null
     * @param cpAfter     White-POV centipawns after the move, or null
     */
    public record Input(String fenBefore, String playedUci, Classification classification, List<String> bestLine,
                        List<String> replyLine, Integer cpBefore, Integer mateBefore, Integer cpAfter,
                        Integer mateAfter, int ply) {
    }

    /** {@code problem}: what the move did wrong; {@code better}: why the engine's choice is better. */
    public record Explanation(String problem, String better) {
    }

    public static Explanation explain(Input in) {
        if (in.classification() == null || !in.classification().atLeast(Classification.INACCURACY)) {
            return null;
        }
        Board before;
        Move played;
        try {
            before = BoardInspector.fromFen(in.fenBefore());
            played = SanCodec.parseUci(before, in.playedUci());
        } catch (IllegalArgumentException e) {
            return null;
        }
        Side mover = before.getSideToMove();
        String me = name(mover);
        String opp = name(mover.flip());
        String playedSan = SanCodec.toSan(before, played);
        Board after = before.clone();
        after.doMove(played);

        Integer myMateBefore = pov(in.mateBefore(), mover);
        Integer myMateAfter = pov(in.mateAfter(), mover);
        String best = in.bestLine().isEmpty() ? null : in.bestLine().get(0);
        String bestSan = best == null ? null : SanCodec.uciToSan(in.fenBefore(), best);
        boolean bestIsPlayed = best != null && best.equals(in.playedUci());

        // ---------------------------------------------------------------- what went wrong
        List<String> problem = new ArrayList<>();
        // material change for the mover over the played move plus the opponent's best reply line
        List<String> playedLine = new ArrayList<>();
        playedLine.add(in.playedUci());
        playedLine.addAll(in.replyLine());
        int replyMaterial = materialSwing(before, playedLine, mover);
        boolean allowedMate = myMateAfter != null && myMateAfter < 0 && (myMateBefore == null || myMateBefore >= 0);
        boolean missedMate = myMateBefore != null && myMateBefore > 0 && (myMateAfter == null || myMateAfter <= 0);

        if (allowedMate) {
            problem.add(String.format("After %s, %s has a forced checkmate in %d%s.", playedSan, opp,
                    Math.abs(myMateAfter), lineSuffix(after.getFen(), in.replyLine(), Math.abs(myMateAfter) * 2 - 1)));
        } else if (missedMate) {
            problem.add(String.format("%s had a forced checkmate in %d, and %s lets it slip.", me, myMateBefore,
                    playedSan));
        }

        if (!allowedMate && replyMaterial <= -1) {
            String capture = firstCaptureBy(after, in.replyLine(), mover.flip());
            String hung = hangingDescription(before, played, after, in.replyLine());
            if (hung != null) {
                problem.add(hung);
            } else if (capture != null) {
                problem.add(String.format("%s allows %s, and %s comes out %s ahead%s.", playedSan, capture, opp,
                        material(-replyMaterial), lineSuffix(after.getFen(), in.replyLine(), 4)));
            } else {
                problem.add(String.format("%s lets %s win %s%s.", playedSan, opp, material(-replyMaterial),
                        lineSuffix(after.getFen(), in.replyLine(), 4)));
            }
        }

        if (problem.isEmpty()) {
            String trade = tradeDescription(before, played, playedSan, after, in.replyLine(), replyMaterial);
            String quiet = trade != null ? trade : quietProblem(before, played, playedSan, mover, in.ply());
            if (quiet != null) {
                problem.add(quiet);
            }
            String threat = replyThreat(after, in.replyLine(), opp, problem.isEmpty() ? playedSan : "It also");
            if (threat != null) {
                problem.add(threat);
            }
            if (problem.isEmpty()) {
                problem.add(String.format("%s doesn't lose material right away, but it gives %s an easier position.",
                        playedSan, opp));
            }
        }
        problem.add(evalShift(in));

        // ---------------------------------------------------------------- what was better
        String better = null;
        if (bestSan != null && !bestIsPlayed) {
            better = betterIdea(before, in, mover, bestSan, myMateBefore, replyMaterial);
        }
        return new Explanation(String.join(" ", problem), better);
    }

    // ---------------------------------------------------------------- problem helpers

    /** Describes a piece the opponent's best reply wins: just moved there, or already attacked and ignored. */
    private static String hangingDescription(Board before, Move played, Board after, List<String> reply) {
        if (reply.isEmpty()) {
            return null;
        }
        Move r;
        try {
            r = SanCodec.parseUci(after, reply.get(0));
        } catch (IllegalArgumentException e) {
            return null;
        }
        Piece victim = after.getPiece(r.getTo());
        if (victim == Piece.NONE || victim.getPieceType() == PieceType.PAWN) {
            return null;
        }
        if (!BoardInspector.isEnPrise(after, r.getTo())) {
            return null;
        }
        String piece = pieceName(victim.getPieceType());
        String sq = sq(r.getTo());
        String replySan = SanCodec.toSan(after, r);
        String playedSan = SanCodec.toSan(before, played);
        if (r.getTo() == played.getTo()) {
            return String.format("%s puts the %s on %s where it isn't safe: %s can just take it with %s.",
                    playedSan, piece, sq, name(after.getSideToMove()), replySan);
        }
        if (before.getPiece(r.getTo()) == victim && BoardInspector.isEnPrise(before, r.getTo())) {
            return String.format("The %s on %s was already under attack, and %s does nothing about it, so %s wins it.",
                    piece, sq, playedSan, replySan);
        }
        return String.format("%s leaves the %s on %s unprotected, and %s wins it.", playedSan, piece, sq, replySan);
    }

    /** A capture answered by a recapture that leaves material level: name the trade and who it helps. */
    private static String tradeDescription(Board before, Move played, String playedSan, Board after,
                                           List<String> reply, int netMaterial) {
        Piece captured = before.getPiece(played.getTo());
        if (captured == Piece.NONE || reply.isEmpty() || netMaterial <= -1) {
            return null;
        }
        if (BoardInspector.value(captured.getPieceType()) != BoardInspector.value(before.getPiece(played.getFrom()).getPieceType())) {
            return null; // not an even trade
        }
        Move r;
        try {
            r = SanCodec.parseUci(after, reply.get(0));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (r.getTo() != played.getTo()) {
            return null;
        }
        PieceType mine = before.getPiece(played.getFrom()).getPieceType();
        PieceType recapturer = after.getPiece(r.getFrom()).getPieceType();
        String rSan = SanCodec.toSan(after, r);
        String opp = name(after.getSideToMove());
        String what = mine == captured.getPieceType()
                ? String.format("trades %s for %s", article(mine), article(captured.getPieceType()))
                : String.format("gives up the %s for the %s on %s", pieceName(mine), pieceName(captured.getPieceType()),
                        sq(played.getTo()));
        return String.format("%s %s. That trade is even, but after %s %s's %s comes into play on %s, and the trade suits %s.",
                playedSan, what, rSan, opp, pieceName(recapturer), sq(r.getTo()), opp);
    }

    private static String article(PieceType t) {
        return "a " + pieceName(t);
    }

    /** Positional problems that can be read straight off the board. */
    private static String quietProblem(Board before, Move played, String playedSan, Side mover, int ply) {
        Piece piece = before.getPiece(played.getFrom());
        PieceType type = piece.getPieceType();
        boolean opening = ply <= 24;
        List<String> undeveloped = undevelopedMinors(before, mover);

        if (type == PieceType.KING && Math.abs(played.getTo().getFile().ordinal() - played.getFrom().getFile().ordinal()) < 2
                && hasCastlingRights(before, mover)) {
            return String.format("Moving the king with %s gives up the right to castle, leaving the king exposed in the centre.",
                    playedSan);
        }
        if (opening && type == PieceType.PAWN && isFlankFile(played.getFrom()) && !undeveloped.isEmpty()) {
            return String.format("%s spends a move on a side pawn while %s still %s on %s starting square%s.",
                    playedSan, joinList(undeveloped), undeveloped.size() == 1 ? "sits" : "sit",
                    undeveloped.size() == 1 ? "its" : "their", undeveloped.size() == 1 ? "" : "s");
        }
        if (opening && type == PieceType.QUEEN && undeveloped.size() >= 2) {
            return String.format("%s brings the queen out early while the minor pieces are still at home; the queen can be chased around, costing time.",
                    playedSan);
        }
        boolean capture = before.getPiece(played.getTo()) != Piece.NONE;
        if (opening && !capture && type != PieceType.PAWN && type != PieceType.KING
                && !isHomeSquare(played.getFrom(), piece) && undeveloped.size() >= 2) {
            return String.format("%s moves a piece that is already developed instead of bringing out %s.", playedSan,
                    joinList(undeveloped));
        }
        if (type == PieceType.PAWN && shieldsKing(before, played.getFrom(), mover)) {
            return String.format("%s pushes a pawn in front of %s's own king, loosening its shelter.", playedSan,
                    name(mover));
        }
        return null;
    }

    private static String replyThreat(Board after, List<String> reply, String opp, String subject) {
        if (reply.isEmpty()) {
            return null;
        }
        try {
            Move r = SanCodec.parseUci(after, reply.get(0));
            String san = SanCodec.toSan(after, r);
            if (SanCodec.givesCheck(after, r)) {
                return String.format("%s lets %s seize the initiative with %s.", subject, opp, san);
            }
        } catch (IllegalArgumentException ignored) {
            // engine line not legal here: say nothing
        }
        return null;
    }

    private static String evalShift(Input in) {
        String from = evalText(in.cpBefore(), in.mateBefore());
        String to = evalText(in.cpAfter(), in.mateAfter());
        return String.format("Stockfish's evaluation goes from %s to %s.", from, to);
    }

    // ---------------------------------------------------------------- better-move helpers

    private static String betterIdea(Board before, Input in, Side mover, String bestSan, Integer myMateBefore,
                                     int replyMaterial) {
        Move best;
        try {
            best = SanCodec.parseUci(before, in.bestLine().get(0));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (myMateBefore != null && myMateBefore > 0) {
            return String.format("%s starts a forced checkmate in %d%s.", bestSan, myMateBefore,
                    lineSuffix(in.fenBefore(), in.bestLine(), myMateBefore * 2 - 1));
        }
        int bestMaterial = materialSwing(before, in.bestLine(), mover);
        if (bestMaterial >= 1 && bestMaterial > replyMaterial) {
            String gain = replyMaterial >= 1
                    ? "comes out even further ahead in material"
                    : "wins " + material(bestMaterial);
            return String.format("%s was stronger: it %s%s.", bestSan, gain,
                    lineSuffix(in.fenBefore(), in.bestLine(), 5));
        }
        Piece moving = before.getPiece(best.getFrom());
        Piece target = before.getPiece(best.getTo());
        List<String> reasons = new ArrayList<>();
        if (moving.getPieceType() == PieceType.KING
                && Math.abs(best.getTo().getFile().ordinal() - best.getFrom().getFile().ordinal()) == 2) {
            reasons.add("castles, tucking the king away and connecting the rooks");
        } else if (target != Piece.NONE) {
            reasons.add(String.format("captures the %s on %s", pieceName(target.getPieceType()), sq(best.getTo())));
        } else if (isMinor(moving.getPieceType()) && isHomeSquare(best.getFrom(), moving)) {
            reasons.add(String.format("develops the %s", pieceName(moving.getPieceType())));
        } else if (moving.getPieceType() == PieceType.PAWN && isCentralPawnPush(best, mover)) {
            reasons.add("fights for the centre");
        }
        if (SanCodec.givesCheck(before, best)) {
            reasons.add("gives check");
        }
        String attacked = newlyAttacked(before, best, mover);
        if (attacked != null && target == Piece.NONE) {
            reasons.add("attacks the " + attacked);
        }
        if (reasons.isEmpty()) {
            return String.format("Stockfish prefers %s, keeping the position at %s.", bestSan,
                    evalText(in.cpBefore(), in.mateBefore()));
        }
        return String.format("%s was better: it %s.", bestSan, joinList(reasons));
    }

    /** A piece worth 3+ (or the king's square excluded) that the moved piece attacks after the move but not before. */
    private static String newlyAttacked(Board before, Move move, Side mover) {
        Board after = before.clone();
        after.doMove(move);
        Square to = move.getTo();
        PieceType bestType = null;
        Square bestSq = null;
        for (Square s : Bitboard.bbToSquareList(after.getBitboard(mover.flip()))) {
            Piece p = after.getPiece(s);
            if (p.getPieceType() == PieceType.KING || BoardInspector.value(p.getPieceType()) < 3) {
                continue;
            }
            long attackersAfter = after.squareAttackedBy(s, mover);
            if ((attackersAfter & to.getBitboard()) == 0L) {
                continue;
            }
            long attackersBefore = before.squareAttackedBy(s, mover);
            if ((attackersBefore & move.getFrom().getBitboard()) != 0L) {
                continue; // the piece already attacked it from its old square
            }
            if (bestType == null || BoardInspector.value(p.getPieceType()) > BoardInspector.value(bestType)) {
                bestType = p.getPieceType();
                bestSq = s;
            }
        }
        return bestType == null ? null : pieceName(bestType) + " on " + sq(bestSq);
    }

    // ---------------------------------------------------------------- material along a line

    /**
     * Material change (in pawns, from {@code side}'s point of view) after playing the line from {@code start}.
     * Plays {@value #LINE_PLIES} plies, longer while the last move was a capture so exchanges are completed.
     */
    static int materialSwing(Board start, List<String> line, Side side) {
        Board b = start.clone();
        int startBalance = balance(b, side);
        int played = 0;
        boolean lastWasCapture = false;
        for (String uci : line) {
            if (played >= LINE_PLIES_MAX || (played >= LINE_PLIES && !lastWasCapture)) {
                break;
            }
            Move m;
            try {
                m = SanCodec.parseUci(b, uci);
            } catch (IllegalArgumentException e) {
                break;
            }
            lastWasCapture = SanCodec.isCapture(b, m);
            b.doMove(m);
            played++;
        }
        return balance(b, side) - startBalance;
    }

    private static int balance(Board b, Side side) {
        int mine = 0;
        int theirs = 0;
        for (Square s : Bitboard.bbToSquareList(b.getBitboard())) {
            Piece p = b.getPiece(s);
            int v = BoardInspector.value(p.getPieceType());
            if (p.getPieceSide() == side) {
                mine += v;
            } else {
                theirs += v;
            }
        }
        return mine - theirs;
    }

    private static String firstCaptureBy(Board start, List<String> line, Side capturer) {
        Board b = start.clone();
        for (String uci : line.subList(0, Math.min(line.size(), LINE_PLIES))) {
            Move m;
            try {
                m = SanCodec.parseUci(b, uci);
            } catch (IllegalArgumentException e) {
                return null;
            }
            if (b.getSideToMove() == capturer && b.getPiece(m.getTo()) != Piece.NONE) {
                return String.format("%s, taking the %s on %s", SanCodec.toSan(b, m),
                        pieceName(b.getPiece(m.getTo()).getPieceType()), sq(m.getTo()));
            }
            b.doMove(m);
        }
        return null;
    }

    // ---------------------------------------------------------------- wording

    private static String lineSuffix(String fen, List<String> line, int plies) {
        if (line.isEmpty() || plies <= 0) {
            return "";
        }
        List<String> san = SanCodec.uciLineToSan(fen, line, Math.min(plies, 8));
        return san.isEmpty() ? "" : " (" + String.join(" ", san) + ")";
    }

    static String material(int pawns) {
        return switch (pawns) {
            case 1 -> "a pawn";
            case 2 -> "two pawns";
            case 3 -> "a piece";
            case 4 -> "a piece and a pawn";
            case 5 -> "a rook";
            case 6 -> "a rook and a pawn";
            case 9 -> "the queen";
            default -> pawns + " points of material";
        };
    }

    static String evalText(Integer cp, Integer mate) {
        if (mate != null) {
            if (mate == 0) {
                return cp != null && cp > 0 ? "checkmate for White" : "checkmate for Black";
            }
            return mate > 0 ? "White mates in " + mate : "Black mates in " + Math.abs(mate);
        }
        if (cp == null) {
            return "unclear";
        }
        double pawns = cp / 100.0;
        String num = String.format(Locale.ROOT, "%+.2f", pawns);
        double abs = Math.abs(pawns);
        String side = pawns > 0 ? "White" : "Black";
        String verdict;
        if (abs < 0.3) {
            verdict = "roughly equal";
        } else if (abs < 1.0) {
            verdict = "slightly better for " + side;
        } else if (abs < 2.5) {
            verdict = "clearly better for " + side;
        } else {
            verdict = "winning for " + side;
        }
        return num + " (" + verdict + ")";
    }

    private static List<String> undevelopedMinors(Board b, Side side) {
        List<String> out = new ArrayList<>();
        Rank home = side == Side.WHITE ? Rank.RANK_1 : Rank.RANK_8;
        for (Square s : Bitboard.bbToSquareList(b.getBitboard(side))) {
            Piece p = b.getPiece(s);
            if (s.getRank() != home || !isMinor(p.getPieceType()) || !isHomeSquare(s, p)) {
                continue;
            }
            out.add("the " + pieceName(p.getPieceType()) + " on " + sq(s));
        }
        return out;
    }

    private static boolean isHomeSquare(Square s, Piece p) {
        String f = sq(s);
        char file = f.charAt(0);
        Rank home = p.getPieceSide() == Side.WHITE ? Rank.RANK_1 : Rank.RANK_8;
        if (s.getRank() != home) {
            return false;
        }
        return switch (p.getPieceType()) {
            case KNIGHT -> file == 'b' || file == 'g';
            case BISHOP -> file == 'c' || file == 'f';
            case ROOK -> file == 'a' || file == 'h';
            case QUEEN -> file == 'd';
            default -> false;
        };
    }

    private static boolean isMinor(PieceType t) {
        return t == PieceType.KNIGHT || t == PieceType.BISHOP;
    }

    private static boolean isFlankFile(Square s) {
        char f = sq(s).charAt(0);
        return f == 'a' || f == 'b' || f == 'g' || f == 'h';
    }

    private static boolean isCentralPawnPush(Move m, Side side) {
        char f = sq(m.getTo()).charAt(0);
        int rank = m.getTo().getRank().ordinal() + 1;
        boolean central = f == 'c' || f == 'd' || f == 'e' || f == 'f';
        return central && (side == Side.WHITE ? rank == 4 || rank == 5 : rank == 5 || rank == 4);
    }

    private static boolean hasCastlingRights(Board b, Side side) {
        return b.getCastleRight(side) != com.github.bhlangonijr.chesslib.CastleRight.NONE;
    }

    /** True for an f/g/h (or a/b/c) pawn standing next to its own castled king. */
    private static boolean shieldsKing(Board b, Square pawnSq, Side side) {
        Square king = b.getKingSquare(side);
        int kf = king.getFile().ordinal();
        int pf = pawnSq.getFile().ordinal();
        boolean castledSide = kf >= 6 || kf <= 2;
        int rankGap = Math.abs(pawnSq.getRank().ordinal() - king.getRank().ordinal());
        return castledSide && Math.abs(kf - pf) <= 1 && rankGap <= 2;
    }

    private static String joinList(List<String> items) {
        if (items.size() == 1) {
            return items.get(0);
        }
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.get(items.size() - 1);
    }

    static String pieceName(PieceType t) {
        return t.name().toLowerCase(Locale.ROOT);
    }

    private static String sq(Square s) {
        return s.value().toLowerCase(Locale.ROOT);
    }

    private static String name(Side s) {
        return s == Side.WHITE ? "White" : "Black";
    }

    private static Integer pov(Integer whiteMate, Side side) {
        if (whiteMate == null) {
            return null;
        }
        return side == Side.WHITE ? whiteMate : -whiteMate;
    }
}
