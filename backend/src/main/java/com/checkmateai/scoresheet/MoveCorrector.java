package com.checkmateai.scoresheet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.checkmateai.chess.SanCodec;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;

/**
 * Checks a transcribed move list against the rules of chess and repairs misreads.
 *
 * <p>The game is replayed from the start. For every move:
 * <ul>
 *   <li><b>OK</b>: what was read is a legal move as written.</li>
 *   <li><b>CORRECTED</b>: not legal as read, but exactly one legal move looks like it
 *       (e.g. "Nf6" read as "Nf5", "0-0" for "O-O"). That move is used.</li>
 *   <li><b>UNCLEAR</b>: several legal moves look alike, the reader itself was unsure, or
 *       nothing legal is close. The player must confirm it on the review screen.</li>
 *   <li><b>UNCHECKED</b>: after a move that could not be resolved at all, later moves
 *       cannot be checked until the player fixes it.</li>
 * </ul>
 * Pure and deterministic: no I/O, safe to unit test.
 */
public final class MoveCorrector {

    public enum Status { OK, CORRECTED, UNCLEAR, UNCHECKED }

    /** One half-move as read from the sheet. */
    public record ReadPly(String text, boolean unclear) {
    }

    public record Checked(int ply, int moveNumber, String side, String read, String san, String uci,
                          String fenBefore, Status status, List<String> candidates, String note) {
    }

    public record Result(List<Checked> moves, int ok, int corrected, int unclear, int unchecked,
                         boolean complete, String movetext) {
    }

    /** A misread this close (or closer) to exactly one legal move is corrected automatically. */
    static final double AUTO_CORRECT = 1.0;
    /** The runner-up must be at least this much further away for an automatic correction. */
    static final double CLEAR_MARGIN = 0.5;
    /** Legal moves up to this distance are offered as suggestions. */
    static final double SUGGEST = 2.5;
    static final int MAX_CANDIDATES = 3;

    private static final Pattern LONG = Pattern.compile("^([KQRBN])?([a-h][1-8])[-x]?([a-h][1-8])=?([QRBN])?$");

    /** Characters handwriting readers commonly mix up. Substituting within a group costs half. */
    private static final List<String> CONFUSABLE = List.of(
            "1lI7", "5Ss", "6bG", "8B3", "0Oo", "2Zz", "9gq", "ad", "ce", "hbnk", "NHM", "KRX", "ft", "4h");

    private MoveCorrector() {
    }

    public static Result correct(List<ReadPly> input) {
        List<ReadPly> plies = new ArrayList<>(input);
        while (!plies.isEmpty() && clean(plies.get(plies.size() - 1).text()).isEmpty()) {
            plies.remove(plies.size() - 1);
        }

        Board board = new Board();
        List<Checked> out = new ArrayList<>();
        boolean stopped = false;
        for (int i = 0; i < plies.size(); i++) {
            ReadPly p = plies.get(i);
            int moveNumber = i / 2 + 1;
            String side = i % 2 == 0 ? "white" : "black";
            String read = p.text() == null ? "" : p.text().strip();
            String fen = board.getFen();

            if (stopped) {
                out.add(new Checked(i + 1, moveNumber, side, read, null, null, null, Status.UNCHECKED, List.of(),
                        "Fix the earlier move marked unclear so this one can be checked."));
                continue;
            }
            if (board.isMated() || board.isStaleMate()) {
                stopped = true;
                out.add(new Checked(i + 1, moveNumber, side, read, null, null, fen, Status.UNCHECKED, List.of(),
                        "The game had already ended (" + (board.isMated() ? "checkmate" : "stalemate")
                                + ") before this move."));
                continue;
            }

            Pick pick = interpret(board, clean(read), read);
            if (pick.move == null) {
                stopped = true;
                out.add(new Checked(i + 1, moveNumber, side, read, null, null, fen, Status.UNCLEAR,
                        pick.candidates, pick.note));
                continue;
            }
            Status status = pick.status;
            String note = pick.note;
            List<String> candidates = pick.candidates;
            if (p.unclear() && status != Status.UNCLEAR) {
                status = Status.UNCLEAR;
                note = "The handwriting was hard to read here; please confirm this move.";
                candidates = nearest(board, clean(read), pick.san);
            }
            out.add(new Checked(i + 1, moveNumber, side, read, pick.san, SanCodec.toUci(pick.move), fen, status,
                    candidates, note));
            board.doMove(pick.move);
        }
        return summarize(out);
    }

    private record Pick(Move move, String san, Status status, List<String> candidates, String note) {
    }

    private record Scored(Move move, String san, double distance) {
    }

    private static Pick interpret(Board board, String text, String read) {
        if (text.isEmpty()) {
            return new Pick(null, null, Status.UNCLEAR, List.of(), "Nothing was read for this move.");
        }

        // 1. Legal exactly as written (SanCodec is lenient about check marks and extra disambiguation).
        try {
            Move m = SanCodec.parseSan(board, text);
            return new Pick(m, SanCodec.toSan(board, m), Status.OK, List.of(), null);
        } catch (IllegalArgumentException e) {
            if (e.getMessage() != null && e.getMessage().startsWith("Ambiguous")) {
                List<Scored> same = scoreAll(board, text).stream()
                        .filter(s -> stripDisambiguation(s.san).equals(key(text)))
                        .toList();
                if (!same.isEmpty()) {
                    return new Pick(same.get(0).move, same.get(0).san, Status.UNCLEAR,
                            same.stream().map(Scored::san).limit(MAX_CANDIDATES).toList(),
                            "\"" + read + "\" could be played by more than one piece; pick the right one.");
                }
            }
        }

        // 2. Long algebraic ("e2-e4", "Ng1-f3"): the same move in different notation.
        Matcher lm = LONG.matcher(text);
        if (lm.matches()) {
            String uci = lm.group(2) + lm.group(3) + (lm.group(4) == null ? "" : lm.group(4).toLowerCase(Locale.ROOT));
            try {
                Move m = SanCodec.parseUci(board, uci);
                return new Pick(m, SanCodec.toSan(board, m), Status.OK, List.of(), null);
            } catch (IllegalArgumentException ignored) {
                // fall through to the similarity search
            }
        }

        // 3. Nearest legal moves by handwriting-aware edit distance.
        List<Scored> scored = scoreAll(board, text);
        Scored best = scored.get(0);
        Scored second = scored.size() > 1 ? scored.get(1) : null;
        List<String> suggestions = scored.stream()
                .filter(s -> s.distance <= SUGGEST)
                .map(Scored::san)
                .limit(MAX_CANDIDATES)
                .toList();

        if (best.distance <= AUTO_CORRECT && (second == null || second.distance - best.distance >= CLEAR_MARGIN)) {
            return new Pick(best.move, best.san, Status.CORRECTED, suggestions,
                    "Read as \"" + read + "\", which is not legal here; corrected to " + best.san + ".");
        }
        if (best.distance <= SUGGEST) {
            return new Pick(best.move, best.san, Status.UNCLEAR, suggestions,
                    "Read as \"" + read + "\", which is not legal here; several legal moves look similar.");
        }
        return new Pick(null, null, Status.UNCLEAR,
                scored.stream().map(Scored::san).limit(MAX_CANDIDATES).toList(),
                "Read as \"" + read + "\", which is not legal here, and no legal move looks like it.");
    }

    private static List<String> nearest(Board board, String text, String chosen) {
        List<String> list = new ArrayList<>();
        list.add(chosen);
        for (Scored s : scoreAll(board, text)) {
            if (list.size() >= MAX_CANDIDATES) {
                break;
            }
            if (!s.san.equals(chosen) && s.distance <= SUGGEST) {
                list.add(s.san);
            }
        }
        return list;
    }

    private static List<Scored> scoreAll(Board board, String text) {
        String k = key(text);
        List<Scored> list = new ArrayList<>();
        for (Move m : board.legalMoves()) {
            String san = SanCodec.toSan(board, m);
            list.add(new Scored(m, san, distance(k, key(san))));
        }
        list.sort(Comparator.comparingDouble(Scored::distance).thenComparing(Scored::san));
        return list;
    }

    private static Result summarize(List<Checked> moves) {
        int ok = 0;
        int corrected = 0;
        int unclear = 0;
        int unchecked = 0;
        StringBuilder movetext = new StringBuilder();
        boolean chain = true;
        for (Checked c : moves) {
            switch (c.status) {
                case OK -> ok++;
                case CORRECTED -> corrected++;
                case UNCLEAR -> unclear++;
                case UNCHECKED -> unchecked++;
            }
            if (chain && c.san != null) {
                if (c.side.equals("white")) {
                    movetext.append(movetext.isEmpty() ? "" : " ").append(c.moveNumber).append(". ");
                } else {
                    movetext.append(' ');
                }
                movetext.append(c.san);
            } else {
                chain = false;
            }
        }
        boolean complete = !moves.isEmpty() && unclear == 0 && unchecked == 0;
        return new Result(moves, ok, corrected, unclear, unchecked, complete, movetext.toString());
    }

    /** Tidies common ways of writing a move into SAN-like text. */
    static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.strip().replaceAll("\\s+", "")
                .replace("♔", "K").replace("♚", "K").replace("♕", "Q").replace("♛", "Q")
                .replace("♖", "R").replace("♜", "R").replace("♗", "B").replace("♝", "B")
                .replace("♘", "N").replace("♞", "N")
                .replace('×', 'x').replace(':', 'x')
                .replace('–', '-').replace('—', '-')
                .replaceAll("\\(.*?\\)", "")       // "(ep)", "(e.p.)" and other notes in brackets
                .replace("e.p.", "").replace("ep", "");
        s = s.replaceAll("[!?]+", "").replaceAll("[+#]+$", "");
        if (s.matches("^[0Oo]-?[0Oo]$")) {
            return "O-O";
        }
        if (s.matches("^[0Oo]-?[0Oo]-?[0Oo]$")) {
            return "O-O-O";
        }
        if (s.length() > 2 && s.charAt(0) == 'P' && Character.isLowerCase(s.charAt(1))) {
            s = s.substring(1);
        }
        return s;
    }

    /** Comparison form: capture, check and promotion marks carry no information about which move it is. */
    static String key(String s) {
        return s.replaceAll("[x+#=]", "");
    }

    private static String stripDisambiguation(String san) {
        // "Nbd2" -> "Nd2", "R1e2" -> "Re2"
        String k = key(san);
        return k.length() == 4 && Character.isUpperCase(k.charAt(0)) ? k.charAt(0) + k.substring(2) : k;
    }

    /** Optimal-string-alignment distance with cheaper substitutions for look-alike characters. */
    static double distance(String a, String b) {
        int n = a.length();
        int m = b.length();
        double[][] d = new double[n + 1][m + 1];
        for (int i = 0; i <= n; i++) {
            d[i][0] = i;
        }
        for (int j = 0; j <= m; j++) {
            d[0][j] = j;
        }
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                double sub = d[i - 1][j - 1] + substitution(a.charAt(i - 1), b.charAt(j - 1));
                double v = Math.min(sub, Math.min(d[i - 1][j] + deletion(a.charAt(i - 1)), d[i][j - 1] + 1));
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    v = Math.min(v, d[i - 2][j - 2] + 1);
                }
                d[i][j] = v;
            }
        }
        return d[n][m];
    }

    private static final Set<String> PAIRS = buildPairs();

    private static Set<String> buildPairs() {
        java.util.HashSet<String> pairs = new java.util.HashSet<>();
        for (String group : CONFUSABLE) {
            for (char x : group.toCharArray()) {
                for (char y : group.toCharArray()) {
                    if (x != y) {
                        pairs.add("" + x + y);
                    }
                }
            }
        }
        return Set.copyOf(pairs);
    }

    /** A hand-written "x" (capture) is often read as one of these; capture marks are not compared, so dropping one is cheap. */
    private static final String CAPTURE_LOOKALIKES = "aerX*";

    private static double deletion(char c) {
        return CAPTURE_LOOKALIKES.indexOf(c) >= 0 ? 0.5 : 1;
    }

    private static double substitution(char x, char y) {
        if (x == y) {
            return 0;
        }
        if (Character.toLowerCase(x) == Character.toLowerCase(y) || PAIRS.contains("" + x + y)) {
            return 0.5;
        }
        return 1;
    }
}
