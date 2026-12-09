package com.checkmateai.training;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Decides whether a puzzle trains a given weakness pattern. Pattern codes are
 * produced by the intelligence module's PatternDetector:
 * {@code TAG}, {@code TAG:PIECE}, {@code PHASE:X}, {@code PIECE:X}, {@code TIME_PRESSURE}.
 */
final class PatternPuzzleMatcher {

    private PatternPuzzleMatcher() {
    }

    static boolean matches(String patternCode, Puzzle p) {
        String[] parts = patternCode.split(":");
        String head = parts[0];
        String arg = parts.length > 1 ? parts[1] : null;
        return switch (head) {
            case "PHASE" -> p.getPhase().equals(arg);
            case "PIECE" -> p.getPiece().equals(arg);
            case "TIME_PRESSURE" -> false; // clock skill is not trainable with static positions
            default -> tags(p).contains(head) && (arg == null || arg.equals(p.getThreatPiece()));
        };
    }

    static Set<String> tags(Puzzle p) {
        if (p.getTags() == null || p.getTags().isBlank()) {
            return Set.of();
        }
        return Arrays.stream(p.getTags().split(",")).collect(Collectors.toSet());
    }
}
