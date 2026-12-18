package com.checkmateai.scoresheet;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Scoresheet scanning configuration. The API key comes from the environment (or the
 * git-ignored .env file) and never reaches the frontend.
 */
@ConfigurationProperties(prefix = "checkmate.scoresheet")
public record ScoresheetProperties(String apiKey, String model, String baseUrl, int timeoutSeconds,
                                   int maxImageMb, int maxScansPerHour) {

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public long maxImageBytes() {
        return maxImageMb * 1024L * 1024L;
    }
}
