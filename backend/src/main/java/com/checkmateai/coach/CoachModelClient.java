package com.checkmateai.coach;

import java.util.List;

/**
 * Provider-neutral LLM interface used by the coach. Swapping providers means
 * adding another implementation; prompts and context building are unaffected.
 */
public interface CoachModelClient {

    record Turn(String role, String content) {
    }

    record Reply(String text, String model) {
    }

    boolean configured();

    /** Short provider name shown in the coach status, e.g. "gemini" or "anthropic". */
    default String provider() {
        return "custom";
    }

    String model();

    /** Generates a reply. Throws {@link CoachException} with a user-safe message on failure. */
    Reply complete(String systemPrompt, List<Turn> conversation);
}
