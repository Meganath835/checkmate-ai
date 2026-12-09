package com.checkmateai.intelligence;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import com.checkmateai.analysis.Classification;
import com.checkmateai.analysis.MoveEvaluation;
import com.checkmateai.chess.BoardInspector;
import com.checkmateai.chess.GamePhase;
import com.checkmateai.chess.SanCodec;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;

/**
 * Derives structured, rule-based features for one of the player's moves from
 * the board position and stored Stockfish results. Pure: no I/O.
 */
public final class MoveFeatureExtractor {

    private MoveFeatureExtractor() {
    }

    public record Input(int ply, String fenBefore, String fenAfter, String playedUci, MoveEvaluation evaluation,
                        String opponentBestReplyUci, Long clockMs, Integer baseTimeSeconds) {
    }

    public record Features(GamePhase phase, PieceType piece, Classification classification, double winLoss,
                           Set<WeaknessTag> tags, PieceType threatPiece, PieceType facedThreatPiece, Long clockMs,
                           Boolean timePressure) {
    }

    public static Features extract(Input in) {
        Board before = BoardInspector.fromFen(in.fenBefore());
        Side mover = before.getSideToMove();
        boolean moverWhite = mover == Side.WHITE;
        Move played = SanCodec.parseUci(before, in.playedUci());
        PieceType piece = before.getPiece(played.getFrom()).getPieceType();
        GamePhase phase = GamePhase.of(before, in.ply());
        PieceType facedThreat = BoardInspector.mostValuableEnPrise(before, mover).orElse(null);
        MoveEvaluation e = in.evaluation();
        Classification cls = e.getClassification();

        Set<WeaknessTag> tags = EnumSet.noneOf(WeaknessTag.class);
        PieceType threatPiece = null;

        if (cls.isError()) {
            Integer mateBefore = pov(e.getMateBefore(), moverWhite);
            Integer mateAfter = pov(e.getMateAfter(), moverWhite);
            boolean opponentMatesAfter = mateAfter != null && mateAfter < 0;
            boolean opponentMatedBefore = mateBefore != null && mateBefore < 0;
            if (opponentMatesAfter && !opponentMatedBefore) {
                tags.add(WeaknessTag.ALLOWED_MATE);
            }
            boolean hadMate = mateBefore != null && mateBefore > 0;
            boolean stillMating = mateAfter != null && (mateAfter > 0 || (mateAfter == 0 && signFor(e.getEvalAfterCp(), moverWhite) > 0));
            if (hadMate && !stillMating) {
                tags.add(WeaknessTag.MISSED_MATE);
            }

            Optional<PieceType> lost = materialLostToReply(before, played, in.fenAfter(), in.opponentBestReplyUci());
            if (lost.isPresent()) {
                threatPiece = lost.get();
                boolean wasAlreadyEnPrise = wasEnPriseBefore(before, played, in.fenAfter(), in.opponentBestReplyUci());
                tags.add(wasAlreadyEnPrise ? WeaknessTag.OVERLOOKED_THREAT : WeaknessTag.HUNG_PIECE);
            }

            String best = e.getBestMoveUci();
            if (best != null && !best.equals(in.playedUci())) {
                try {
                    Move bestMove = SanCodec.parseUci(before, best);
                    boolean promotion = bestMove.getPromotion() != null && bestMove.getPromotion() != Piece.NONE;
                    if (SanCodec.isCapture(before, bestMove) || SanCodec.givesCheck(before, bestMove) || promotion) {
                        tags.add(WeaknessTag.MISSED_TACTIC);
                    }
                } catch (IllegalArgumentException ignored) {
                    // stored best move not legal here: skip the rule rather than guess
                }
            }
            if (tags.isEmpty()) {
                tags.add(WeaknessTag.QUIET_ERROR);
            }
        }

        Boolean pressure = null;
        if (in.clockMs() != null) {
            pressure = in.clockMs() < timePressureThresholdMs(in.baseTimeSeconds());
        }
        return new Features(phase, piece, cls, e.getWinLoss(), tags, threatPiece, facedThreat, in.clockMs(), pressure);
    }

    /**
     * Low-clock threshold: 10% of the base time, bounded to 10-60 seconds;
     * 30 seconds when the time control is unknown.
     */
    static long timePressureThresholdMs(Integer baseTimeSeconds) {
        if (baseTimeSeconds == null || baseTimeSeconds <= 0) {
            return 30_000;
        }
        long tenPercent = baseTimeSeconds * 100L;
        return Math.max(10_000, Math.min(60_000, tenPercent));
    }

    /** The non-pawn piece the opponent's best reply wins, if that reply captures an en-prise piece. */
    private static Optional<PieceType> materialLostToReply(Board before, Move played, String fenAfter, String replyUci) {
        if (replyUci == null) {
            return Optional.empty();
        }
        Board after = BoardInspector.fromFen(fenAfter);
        Move reply;
        try {
            reply = SanCodec.parseUci(after, replyUci);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        Piece victim = after.getPiece(reply.getTo());
        if (victim == Piece.NONE) {
            return Optional.empty();
        }
        PieceType type = victim.getPieceType();
        if (type == PieceType.PAWN || type == PieceType.KING) {
            return Optional.empty();
        }
        return BoardInspector.isEnPrise(after, reply.getTo()) ? Optional.of(type) : Optional.empty();
    }

    private static boolean wasEnPriseBefore(Board before, Move played, String fenAfter, String replyUci) {
        Board after = BoardInspector.fromFen(fenAfter);
        Move reply = SanCodec.parseUci(after, replyUci);
        if (reply.getTo() == played.getTo()) {
            return false; // the captured piece is the one just moved
        }
        Piece victimNow = after.getPiece(reply.getTo());
        return before.getPiece(reply.getTo()) == victimNow && BoardInspector.isEnPrise(before, reply.getTo());
    }

    private static Integer pov(Integer whiteMate, boolean moverWhite) {
        if (whiteMate == null) {
            return null;
        }
        return moverWhite ? whiteMate : -whiteMate;
    }

    private static int signFor(Integer whiteCp, boolean moverWhite) {
        if (whiteCp == null) {
            return 0;
        }
        int s = Integer.signum(whiteCp);
        return moverWhite ? s : -s;
    }
}
