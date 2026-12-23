package com.checkmateai.coach;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * LLM provider configuration. Secrets come from the environment and never reach the frontend.
 *
 * @param provider which model answers: "gemini" (default, free tier) or "anthropic" (Claude)
 * @param apiKey   Anthropic key, used when provider is "anthropic"
 * @param model    Claude model, used when provider is "anthropic"
 * @param gemini   Gemini settings, used when provider is "gemini"
 */
@ConfigurationProperties(prefix = "checkmate.coach")
public record CoachProperties(String provider, String apiKey, String model, long maxTokens, int historyMessages,
                              Gemini gemini) {

    /**
     * @param timeoutSeconds per model attempt
     * @param fallbackModels comma-separated models tried in turn when the main one is busy, over quota or slow
     */
    public record Gemini(String apiKey, String model, String baseUrl, int timeoutSeconds, String fallbackModels) {

        public boolean configured() {
            return apiKey != null && !apiKey.isBlank();
        }

        /** The main model followed by the fallbacks, without blanks or repeats. */
        public java.util.List<String> models() {
            java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>();
            all.add(model == null ? "" : model.strip());
            if (fallbackModels != null) {
                for (String m : fallbackModels.split(",")) {
                    if (!m.isBlank()) {
                        all.add(m.strip());
                    }
                }
            }
            return java.util.List.copyOf(all);
        }
    }

    /** Whether the Anthropic (Claude) key is set. */
    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public boolean useAnthropic() {
        return "anthropic".equalsIgnoreCase(provider == null ? "" : provider.strip());
    }
}
