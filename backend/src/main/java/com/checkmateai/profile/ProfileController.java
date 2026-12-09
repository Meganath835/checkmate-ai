package com.checkmateai.profile;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.checkmateai.common.player.CurrentPlayerProvider;
import com.checkmateai.profile.ProfileDtos.ProfileDto;
import com.checkmateai.profile.ProfileDtos.SettingsDto;
import com.checkmateai.profile.ProfileDtos.UpdateProfileRequest;
import com.checkmateai.profile.ProfileDtos.UpdateSettingsRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
public class ProfileController {

    private final ProfileService service;
    private final CurrentPlayerProvider player;

    public ProfileController(ProfileService service, CurrentPlayerProvider player) {
        this.service = service;
        this.player = player;
    }

    @GetMapping("/profile")
    public ProfileDto profile() {
        return service.getProfile(player.currentPlayerId());
    }

    @PutMapping("/profile")
    public ProfileDto updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        return service.updateProfile(player.currentPlayerId(), request);
    }

    @GetMapping("/settings")
    public SettingsDto settings() {
        return service.getSettings(player.currentPlayerId());
    }

    @PutMapping("/settings")
    public SettingsDto updateSettings(@Valid @RequestBody UpdateSettingsRequest request) {
        return service.updateSettings(player.currentPlayerId(), request);
    }
}
