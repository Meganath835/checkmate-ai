package com.checkmateai.game.pgn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits PGN text into games and tokenises each game's headers and main-line
 * movetext. Comments, NAGs and variations are skipped; {@code [%clk h:mm:ss]}
 * comments are attached to the preceding move. Move legality is checked later
 * by {@link GameReplayer}.
 */
public final class PgnParser {

    private static final Set<String> RESULTS = Set.of("1-0", "0-1", "1/2-1/2", "*");
    private static final Pattern MOVE_NUMBER = Pattern.compile("^(\\d+)\\.+(.*)$");
    private static final Pattern CLOCK = Pattern.compile("\\[%clk\\s+(\\d+):(\\d{1,2}):(\\d{1,2}(?:\\.\\d+)?)\\]");

    private PgnParser() {
    }

    public static List<PgnGame> parse(String text) {
        String s = text.replace("﻿", "").replace("\r\n", "\n").replace('\r', '\n');
        List<PgnGame> games = new ArrayList<>();
        Builder current = new Builder();
        int depth = 0;
        int i = 0;
        int n = s.length();
        boolean lineStart = true;

        while (i < n) {
            char c = s.charAt(i);
            if (c == '\n') {
                lineStart = true;
                i++;
                continue;
            }
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '%' && lineStart) {
                i = skipLine(s, i);
                continue;
            }
            lineStart = false;

            if (c == '[' && depth == 0) {
                if (current.hasMovetext()) {
                    games.add(current.build());
                    current = new Builder();
                }
                int end = parseHeader(s, i, current);
                i = end;
                continue;
            }
            if (c == '{') {
                int end = s.indexOf('}', i);
                end = end < 0 ? n : end;
                if (depth == 0) {
                    current.attachComment(s.substring(i + 1, end));
                }
                i = end + 1;
                continue;
            }
            if (c == ';') {
                i = skipLine(s, i);
                continue;
            }
            if (c == '(') {
                depth++;
                i++;
                continue;
            }
            if (c == ')') {
                depth = Math.max(0, depth - 1);
                i++;
                continue;
            }

            int start = i;
            while (i < n && !Character.isWhitespace(s.charAt(i)) && "{}()[;".indexOf(s.charAt(i)) < 0) {
                i++;
            }
            if (i == start) { // stray ']' or similar
                i++;
                continue;
            }
            if (depth > 0) {
                continue;
            }
            String token = s.substring(start, i);
            if (RESULTS.contains(token)) {
                current.result = token;
                games.add(current.build());
                current = new Builder();
                continue;
            }
            handleMoveToken(token, current);
        }
        if (current.hasMovetext() || !current.headers.isEmpty()) {
            games.add(current.build());
        }
        return games;
    }

    private static void handleMoveToken(String token, Builder current) {
        String t = token;
        Matcher number = MOVE_NUMBER.matcher(t);
        if (number.matches()) {
            t = number.group(2);
            if (t.isEmpty()) {
                return;
            }
        }
        if (t.startsWith("$") || t.chars().allMatch(ch -> ch == '.') || t.equalsIgnoreCase("e.p.")) {
            return;
        }
        t = t.replaceAll("[!?]+$", "");
        if (t.isEmpty()) {
            return;
        }
        if (RESULTS.contains(t)) {
            current.result = t;
            return;
        }
        current.moves.add(new PgnGame.PgnMove(t, null));
    }

    private static int parseHeader(String s, int i, Builder current) {
        int n = s.length();
        int j = i + 1;
        while (j < n && Character.isWhitespace(s.charAt(j))) {
            j++;
        }
        int nameStart = j;
        while (j < n && !Character.isWhitespace(s.charAt(j)) && s.charAt(j) != '"' && s.charAt(j) != ']') {
            j++;
        }
        String name = s.substring(nameStart, j);
        while (j < n && s.charAt(j) != '"' && s.charAt(j) != ']') {
            j++;
        }
        StringBuilder value = new StringBuilder();
        if (j < n && s.charAt(j) == '"') {
            j++;
            while (j < n && s.charAt(j) != '"') {
                if (s.charAt(j) == '\\' && j + 1 < n) {
                    j++;
                }
                value.append(s.charAt(j));
                j++;
            }
            j++; // closing quote
        }
        while (j < n && s.charAt(j) != ']' && s.charAt(j) != '\n') {
            j++;
        }
        if (!name.isEmpty()) {
            current.headers.put(name, value.toString().trim());
        }
        return Math.min(n, j + 1);
    }

    private static int skipLine(String s, int i) {
        int end = s.indexOf('\n', i);
        return end < 0 ? s.length() : end;
    }

    static Long parseClockMillis(String comment) {
        Matcher m = CLOCK.matcher(comment);
        if (!m.find()) {
            return null;
        }
        long h = Long.parseLong(m.group(1));
        long min = Long.parseLong(m.group(2));
        double sec = Double.parseDouble(m.group(3));
        return h * 3_600_000L + min * 60_000L + Math.round(sec * 1000);
    }

    private static final class Builder {
        final Map<String, String> headers = new LinkedHashMap<>();
        final List<PgnGame.PgnMove> moves = new ArrayList<>();
        String result;

        boolean hasMovetext() {
            return !moves.isEmpty() || result != null;
        }

        void attachComment(String comment) {
            if (moves.isEmpty()) {
                return;
            }
            Long clock = parseClockMillis(comment);
            if (clock != null) {
                int last = moves.size() - 1;
                moves.set(last, new PgnGame.PgnMove(moves.get(last).san(), clock));
            }
        }

        PgnGame build() {
            String r = result != null ? result : headers.getOrDefault("Result", "*");
            if (!RESULTS.contains(r)) {
                r = "*";
            }
            return new PgnGame(Map.copyOf(headers), List.copyOf(moves), r);
        }
    }
}
