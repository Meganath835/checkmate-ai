package com.checkmateai.scoresheet;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Scoresheet scanning configuration. Keys and tokens come from the environment (or the
 * git-ignored .env file) and never reach the frontend.
 *
 * @param apiKey   Gemini key (provider "gemini")
 * @param model    Gemini model (provider "gemini")
 * @param provider which reader is used: "paddle" (default, local OpenCV + PaddleOCR service) or "gemini"
 * @param paddle   local OCR service settings (provider "paddle")
 */
@ConfigurationProperties(prefix = "checkmate.scoresheet")
public record ScoresheetProperties(String apiKey, String model, String baseUrl, int timeoutSeconds,
                                   int maxImageMb, int maxScansPerHour, String provider, Paddle paddle) {

    /** The local OCR service (ocr-service/service.py). */
    public record Paddle(String url, String token, int timeoutSeconds) {

        public boolean configured() {
            return url != null && !url.isBlank();
        }
    }

    /** Whether the Gemini key is set. */
    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }

    public boolean useGemini() {
        return "gemini".equalsIgnoreCase(provider == null ? "" : provider.strip());
    }

    public long maxImageBytes() {
        return maxImageMb * 1024L * 1024L;
    }
}
