package com.checkmateai.game;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.checkmateai.game.pgn.GameReplayer.ReplayedMove;

/** Pure helpers that extract normalised metadata from PGN header values. */
final class GameMetadata {

    private static final Pattern DATE = Pattern.compile("^(\\d{4})[.\\-/](\\d{2})[.\\-/](\\d{2})$");
    private static final Pattern TIME_CONTROL = Pattern.compile("^(?:\\d+/)?(\\d+)(?:\\+(\\d+))?");

    private GameMetadata() {
    }

    static LocalDate parseDate(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher m = DATE.matcher(raw.trim());
        if (!m.matches()) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    static Integer parseElo(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            int v = Integer.parseInt(raw.trim());
            return v > 0 && v < 4000 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Returns {base, increment} in seconds, or null when the time control is absent or unparseable. */
    static int[] parseTimeControl(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher m = TIME_CONTROL.matcher(raw.trim());
        if (!m.find()) {
            return null;
        }
        int base = Integer.parseInt(m.group(1));
        int inc = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
        return base > 0 ? new int[]{base, inc} : null;
    }

    /** Determines the player's side by matching known usernames against the header names. */
    static String resolveColor(String white, String black, List<String> usernames) {
        boolean isWhite = matches(white, usernames);
        boolean isBlack = matches(black, usernames);
        if (isWhite == isBlack) {
            return null; // neither or both: ambiguous, the user decides
        }
        return isWhite ? "WHITE" : "BLACK";
    }

    private static boolean matches(String name, List<String> usernames) {
        if (name == null) {
            return false;
        }
        String n = name.trim().toLowerCase(Locale.ROOT);
        return usernames.stream().anyMatch(u -> u.trim().toLowerCase(Locale.ROOT).equals(n));
    }

    static String dedupHash(String white, String black, String rawDate, String result, List<ReplayedMove> moves) {
        StringBuilder sb = new StringBuilder();
        sb.append(lower(white)).append('|').append(lower(black)).append('|').append(lower(rawDate)).append('|')
                .append(result).append('|');
        if (!moves.isEmpty()) {
            sb.append(moves.get(0).fenBefore()).append('|');
        }
        for (ReplayedMove m : moves) {
            sb.append(m.uci()).append(' ');
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String truncate(String v, int max) {
        if (v == null) {
            return null;
        }
        return v.length() <= max ? v : v.substring(0, max);
    }

    private static String lower(String v) {
        return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
    }
}
