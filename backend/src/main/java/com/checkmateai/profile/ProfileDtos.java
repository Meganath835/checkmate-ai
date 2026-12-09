package com.checkmateai.profile;

import java.util.List;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class ProfileDtos {

    private ProfileDtos() {
    }

    public record ProfileDto(long id, String displayName, Integer rating, String ratingType, List<String> usernames) {
    }

    public record UpdateProfileRequest(
            @NotBlank @Size(max = 80) String displayName,
            @Min(100) @Max(3500) Integer rating,
            @Pattern(regexp = "BULLET|BLITZ|RAPID|CLASSICAL|FIDE|OTHER") String ratingType,
            @NotNull @Size(max = 10) List<@NotBlank @Size(max = 80) String> usernames) {
    }

    public record SettingsDto(PlayerSettings.ExplanationLevel explanationLevel,
                              PlayerSettings.CoachVerbosity coachVerbosity,
                              int analysisDepth,
                              boolean showCoordinates,
                              boolean autoAnalyze) {
    }

    public record UpdateSettingsRequest(
            @NotNull PlayerSettings.ExplanationLevel explanationLevel,
            @NotNull PlayerSettings.CoachVerbosity coachVerbosity,
            @Min(10) @Max(22) int analysisDepth,
            boolean showCoordinates,
            boolean autoAnalyze) {
    }
}
