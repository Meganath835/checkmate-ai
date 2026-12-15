package com.checkmateai.common.player;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Single-player mode ({@code checkmate.auth.enabled=false}): one local player profile, seeded by
 * migration V2, owns all data and nobody logs in. The id is looked up once and cached. With
 * accounts enabled, {@code SessionPlayerProvider} is used instead.
 */
@Component
@ConditionalOnProperty(prefix = "checkmate.auth", name = "enabled", havingValue = "false")
public class LocalPlayerProvider implements CurrentPlayerProvider {

    private final JdbcTemplate jdbc;
    private volatile Long cachedId;

    public LocalPlayerProvider(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long currentPlayerId() {
        Long id = cachedId;
        if (id == null) {
            id = jdbc.queryForObject("select min(id) from player_profile", Long.class);
            if (id == null) {
                throw new IllegalStateException("Local player profile is missing; check database migrations");
            }
            cachedId = id;
        }
        return id;
    }
}
