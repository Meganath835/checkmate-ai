package com.checkmateai.scoresheet;

import java.util.List;

/**
 * Provider-neutral interface for reading a photographed scoresheet. Swapping
 * Gemini for another model (Claude, a local Qwen-VL, ...) means adding another
 * implementation; chess-rule correction and the API are unaffected.
 *
 * <p>A reader only transcribes what is written. It must not invent or "fix"
 * moves: {@link MoveCorrector} does that against the rules of chess.
 */
public interface ScoresheetReader {

    /** One numbered row of the sheet. A blank cell is an empty string. */
    record Row(int number, String white, String black, boolean whiteUnclear, boolean blackUnclear) {
    }

    /** What was written on the sheet. Header fields are empty strings when not readable. */
    record Sheet(boolean scoresheet, String white, String black, String event, String date, String result,
                 List<Row> rows) {
    }

    boolean configured();

    String provider();

    String model();

    /** What to set up when {@link #configured()} is false; shown to the user. */
    default String setupHint() {
        return "Set GEMINI_API_KEY on the backend.";
    }

    /**
     * Reads the image. Throws {@link com.checkmateai.common.error.ApiException} with a
     * user-safe message on failure.
     */
    Sheet read(byte[] image, ImageType type);
}
