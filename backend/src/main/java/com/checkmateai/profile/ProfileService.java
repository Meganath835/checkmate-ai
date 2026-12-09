package com.checkmateai.profile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.profile.ProfileDtos.ProfileDto;
import com.checkmateai.profile.ProfileDtos.SettingsDto;
import com.checkmateai.profile.ProfileDtos.UpdateProfileRequest;
import com.checkmateai.profile.ProfileDtos.UpdateSettingsRequest;

@Service
public class ProfileService {

    private final PlayerProfileRepository profiles;
    private final PlayerSettingsRepository settings;

    ProfileService(PlayerProfileRepository profiles, PlayerSettingsRepository settings) {
        this.profiles = profiles;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public ProfileDto getProfile(long playerId) {
        return toDto(load(playerId));
    }

    @Transactional
    public ProfileDto updateProfile(long playerId, UpdateProfileRequest request) {
        PlayerProfile profile = load(playerId);
        profile.setDisplayName(request.displayName().trim());
        profile.setRating(request.rating());
        profile.setRatingType(request.ratingType());
        replaceAliases(profile, request.usernames());
        profile.touch();
        return toDto(profile);
    }

    /** Adds a username if not already present (case-insensitive). Used by PGN import. */
    @Transactional
    public void addUsernameIfAbsent(long playerId, String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        PlayerProfile profile = load(playerId);
        String trimmed = username.trim();
        boolean exists = profile.getAliases().stream()
                .anyMatch(a -> a.getUsername().equalsIgnoreCase(trimmed));
        if (!exists) {
            profile.getAliases().add(new PlayerAlias(profile, trimmed));
            profile.touch();
        }
    }

    @Transactional(readOnly = true)
    public List<String> usernames(long playerId) {
        return load(playerId).getAliases().stream().map(PlayerAlias::getUsername).toList();
    }

    @Transactional
    public SettingsDto getSettings(long playerId) {
        return toDto(loadSettings(playerId));
    }

    @Transactional
    public SettingsDto updateSettings(long playerId, UpdateSettingsRequest request) {
        PlayerSettings s = loadSettings(playerId);
        s.setExplanationLevel(request.explanationLevel());
        s.setCoachVerbosity(request.coachVerbosity());
        s.setAnalysisDepth(request.analysisDepth());
        s.setShowCoordinates(request.showCoordinates());
        s.setAutoAnalyze(request.autoAnalyze());
        return toDto(s);
    }

    private void replaceAliases(PlayerProfile profile, List<String> usernames) {
        Map<String, String> unique = new LinkedHashMap<>();
        for (String u : usernames) {
            String trimmed = u.trim();
            unique.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
        }
        // Keep existing rows that are still wanted, so ids stay stable.
        profile.getAliases().removeIf(a -> !unique.containsKey(a.getUsername().toLowerCase(Locale.ROOT)));
        for (String username : unique.values()) {
            boolean present = profile.getAliases().stream()
                    .anyMatch(a -> a.getUsername().equalsIgnoreCase(username));
            if (!present) {
                profile.getAliases().add(new PlayerAlias(profile, username));
            }
        }
    }

    private PlayerProfile load(long playerId) {
        return profiles.findById(playerId).orElseThrow(() -> ApiException.notFound("Player profile"));
    }

    private PlayerSettings loadSettings(long playerId) {
        return settings.findById(playerId).orElseGet(() -> settings.save(new PlayerSettings(playerId)));
    }

    private static ProfileDto toDto(PlayerProfile p) {
        return new ProfileDto(p.getId(), p.getDisplayName(), p.getRating(), p.getRatingType(),
                p.getAliases().stream().map(PlayerAlias::getUsername).toList());
    }

    private static SettingsDto toDto(PlayerSettings s) {
        return new SettingsDto(s.getExplanationLevel(), s.getCoachVerbosity(), s.getAnalysisDepth(),
                s.isShowCoordinates(), s.isAutoAnalyze());
    }
}
