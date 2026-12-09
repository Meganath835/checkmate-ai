package com.checkmateai.profile;

import org.springframework.data.jpa.repository.JpaRepository;

final class ProfileRepositories {
    private ProfileRepositories() {
    }
}

interface PlayerProfileRepository extends JpaRepository<PlayerProfile, Long> {
}

interface PlayerSettingsRepository extends JpaRepository<PlayerSettings, Long> {
}
