package com.checkmateai.scoresheet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    /** Whole-game search: how many alternative move sequences are kept, and moves tried per ply. */
    static final int BEAM_WIDTH = 12;
    static final int BRANCH = 5;
    /** Cost of a ply that can't be matched at all: more than any accepted match, so matching wins. */
    static final double STOP_COST = SUGGEST + 0.5;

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

        // Decide the whole game at once, so later moves can overrule an early misread
        // instead of being judged against a wrong position (the "domino effect").
        List<Move> path = search(plies);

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
            Move chosen = i < path.size() ? path.get(i) : null;
            if (pick.move == null || chosen == null) {
                stopped = true;
                out.add(new Checked(i + 1, moveNumber, side, read, null, null, fen, Status.UNCLEAR,
                        pick.candidates, pick.note));
                continue;
            }
            if (!sameMove(chosen, pick.move)) {
                pick = overruled(board, clean(read), read, pick, chosen);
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

        if (best.distance <= AUTO_CORRECT && (second == null || second.distance - best.distance >= CLEAR_MARGIN)
                && strictDistance(text, best.san) <= AUTO_CORRECT) {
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

    // ------------------------------------------------------------------ whole-game search

    private record Path(Board board, List<Move> moves, double cost, boolean stopped) {
    }

    /**
     * Beam search over the game: at each ply every kept sequence is extended by the legal moves
     * that look like what was written (cost = handwriting distance, 0 when legal as written).
     * Returns the cheapest sequence; it ends early where nothing legal fits a ply.
     */
    static List<Move> search(List<ReadPly> plies) {
        List<Path> beam = List.of(new Path(new Board(), List.of(), 0, false));
        for (ReadPly p : plies) {
            String text = clean(p.text());
            Map<String, Path> next = new LinkedHashMap<>();
            for (Path s : beam) {
                if (s.board.isMated() || s.board.isStaleMate()) {
                    // The game is over: anything written after it is not a move, so it costs nothing.
                    keepCheapest(next, "over:" + uciLine(s.moves), new Path(s.board, s.moves, s.cost, true));
                    continue;
                }
                List<Scored> options = s.stopped ? List.of() : candidates(s.board, text);
                if (options.isEmpty()) {
                    keepCheapest(next, "stop:" + uciLine(s.moves), new Path(s.board, s.moves, s.cost + STOP_COST, true));
                    continue;
                }
                for (Scored o : options) {
                    Board b = s.board.clone();
                    b.doMove(o.move);
                    List<Move> moves = new ArrayList<>(s.moves);
                    moves.add(o.move);
                    keepCheapest(next, b.getFen(), new Path(b, moves, s.cost + o.distance, false));
                }
            }
            beam = next.values().stream()
                    .sorted(Comparator.comparingDouble(Path::cost))
                    .limit(BEAM_WIDTH)
                    .toList();
        }
        return beam.isEmpty() ? List.of() : beam.get(0).moves;
    }

    /** Legal moves that could be what was written, cheapest first. */
    private static List<Scored> candidates(Board board, String text) {
        if (text.isEmpty()) {
            return List.of();
        }
        String exact = null;
        try {
            exact = SanCodec.toUci(SanCodec.parseSan(board, text));
        } catch (IllegalArgumentException ignored) {
            // not legal exactly as written
        }
        Matcher lm = LONG.matcher(text);
        String longUci = lm.matches()
                ? lm.group(2) + lm.group(3) + (lm.group(4) == null ? "" : lm.group(4).toLowerCase(Locale.ROOT)) : null;
        String k = key(text);
        List<Scored> out = new ArrayList<>();
        for (Scored s : scoreAll(board, text)) {
            String uci = SanCodec.toUci(s.move);
            boolean asWritten = uci.equals(exact) || uci.equals(longUci) || stripDisambiguation(s.san).equals(k);
            double d = asWritten ? 0 : s.distance;
            if (d <= SUGGEST) {
                out.add(new Scored(s.move, s.san, d));
            }
        }
        out.sort(Comparator.comparingDouble(Scored::distance));
        return out.size() > BRANCH ? out.subList(0, BRANCH) : out;
    }

    private static void keepCheapest(Map<String, Path> paths, String key, Path p) {
        Path old = paths.get(key);
        if (old == null || p.cost < old.cost) {
            paths.put(key, p);
        }
    }

    private static String uciLine(List<Move> moves) {
        StringBuilder sb = new StringBuilder();
        for (Move m : moves) {
            sb.append(SanCodec.toUci(m)).append(' ');
        }
        return sb.toString();
    }

    private static boolean sameMove(Move a, Move b) {
        return SanCodec.toUci(a).equals(SanCodec.toUci(b));
    }

    /** The whole-game choice differs from the best local reading: use it, but ask the player to confirm. */
    private static Pick overruled(Board board, String text, String read, Pick local, Move chosen) {
        String san = SanCodec.toSan(board, chosen);
        if (local.status == Status.UNCLEAR && local.candidates.contains(san)) {
            List<String> c = new ArrayList<>(local.candidates);
            c.remove(san);
            c.add(0, san);
            return new Pick(chosen, san, Status.UNCLEAR, c, local.note);
        }
        List<String> c = new ArrayList<>(nearest(board, text, san));
        if (local.san != null && !c.contains(local.san)) {
            c.add(Math.min(1, c.size()), local.san);
        }
        return new Pick(chosen, san, Status.UNCLEAR, c.size() > MAX_CANDIDATES ? c.subList(0, MAX_CANDIDATES) : c,
                "Read as \"" + read + "\". " + san + " fits the moves that follow better than "
                        + (local.san == null ? "the reading" : local.san) + "; please confirm.");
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
            // Players often leave out the disambiguation ("Nd2" for "Nbd2"), so compare both forms.
            list.add(new Scored(m, san, Math.min(distance(k, key(san)), distance(k, stripDisambiguation(san)))));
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
        return distance(a, b, 1);
    }

    /**
     * Distance for deciding an automatic correction: inserting a character that isn't on the page,
     * or dropping one that is, costs {@code STRICT_GAP}, so only look-alike swaps stay cheap.
     * A fix that has to invent or discard a real character is a guess and needs the player.
     */
    static double strictDistance(String read, String san) {
        String k = key(read);
        return Math.min(distance(k, key(san), STRICT_GAP), distance(k, stripDisambiguation(san), STRICT_GAP));
    }

    private static final double STRICT_GAP = 3;

    private static double distance(String a, String b, double gap) {
        int n = a.length();
        int m = b.length();
        double[][] d = new double[n + 1][m + 1];
        for (int i = 1; i <= n; i++) {
            d[i][0] = d[i - 1][0] + deletion(a.charAt(i - 1), gap);
        }
        for (int j = 1; j <= m; j++) {
            d[0][j] = j * gap;
        }
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                double sub = d[i - 1][j - 1] + substitution(a.charAt(i - 1), b.charAt(j - 1));
                double v = Math.min(sub, Math.min(d[i - 1][j] + deletion(a.charAt(i - 1), gap), d[i][j - 1] + gap));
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

    private static double deletion(char c, double gap) {
        return CAPTURE_LOOKALIKES.indexOf(c) >= 0 ? 0.5 : gap;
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
