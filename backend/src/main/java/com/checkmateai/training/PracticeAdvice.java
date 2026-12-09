package com.checkmateai.training;

/**
 * Static, rule-based practice advice keyed by pattern type. This is generic
 * coaching guidance (clearly not engine output and not AI-generated); the
 * evidence that the advice applies comes from the detected pattern.
 */
final class PracticeAdvice {

    private PracticeAdvice() {
    }

    static String forPattern(String code) {
        String head = code.split(":")[0];
        return switch (head) {
            case "HUNG_PIECE" -> "Before releasing each move, check every square your moved piece and the pieces it "
                    + "was defending can be captured on. Solve your puzzle deck focusing on keeping material safe.";
            case "OVERLOOKED_THREAT" -> "Make a habit of asking \"what does my opponent's last move attack?\" before "
                    + "planning your own move. Your puzzles start from positions where a threat was already on the board.";
            case "MISSED_TACTIC" -> "Scan checks, captures and threats (in that order) for both sides every move. "
                    + "Your tactical puzzles come from moments where a forcing move was available.";
            case "ALLOWED_MATE" -> "When your king is exposed, look at every opponent check before moving. "
                    + "Practise the positions where a mating attack was allowed.";
            case "MISSED_MATE" -> "When the opponent's king is exposed, calculate all checks first. "
                    + "Your deck includes positions where a forced mate was available.";
            case "QUIET_ERROR" -> "These errors are strategic. Review the engine's preferred plan in each linked "
                    + "position and compare it with your move; positional puzzles ask you to find the best quiet move.";
            case "PHASE" -> "Focus review time on this phase of the game: replay the linked positions and solve the "
                    + "puzzles drawn from it.";
            case "PIECE" -> "Before moving this piece, double-check what it was defending and whether its new square is safe.";
            case "TIME_PRESSURE" -> "Budget your clock: aim to keep at least 10% of your base time for the final phase, "
                    + "and use simpler, safer moves when short of time.";
            default -> "Review the linked positions and solve the related puzzles.";
        };
    }
}
