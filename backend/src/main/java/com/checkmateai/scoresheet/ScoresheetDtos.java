package com.checkmateai.scoresheet;

import java.util.List;

import com.checkmateai.scoresheet.MoveCorrector.Checked;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class ScoresheetDtos {

    private ScoresheetDtos() {
    }

    public record ScanStatus(boolean configured, String provider, String model, int maxImageMb) {
    }

    public record Headers(String white, String black, String event, String date, String result) {
    }

    public record Counts(int ok, int corrected, int unclear, int unchecked) {
    }

    /**
     * A game read from a scoresheet, not yet saved. {@code pgn} covers the moves up to the
     * first one that could not be resolved; when {@code complete} is true it is the whole game
     * and can be sent to the normal PGN import.
     */
    public record Draft(Headers headers, List<Checked> moves, Counts counts, boolean complete, String pgn,
                        String provider, String model) {
    }

    /**
     * One half-move on the review screen. {@code unclear} keeps a move the player has not
     * confirmed yet flagged, so re-checking after an edit never silently accepts it.
     */
    public record MoveInput(@NotNull @Size(max = 20) String text, Boolean unclear) {
    }

    /** The review screen sends the player's edited move list back to be checked again. */
    public record ValidateRequest(@Valid Headers headers,
                                  @NotNull @Size(max = 600) List<@NotNull @Valid MoveInput> moves) {
    }
}
