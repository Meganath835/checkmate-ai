package com.checkmateai.coach;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** LLM provider configuration. Secrets come from the environment and never reach the frontend. */
@ConfigurationProperties(prefix = "checkmate.coach")
public record CoachProperties(String apiKey, String model, long maxTokens, int historyMessages) {

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }
}
