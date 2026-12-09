package com.checkmateai.common.events;

import java.util.List;

/**
 * Application events used to decouple modules: game management does not call
 * analysis, and analysis does not call the intelligence engine directly.
 */
public final class DomainEvents {

    private DomainEvents() {
    }

    /** Games were imported and committed. */
    public record GamesImported(long playerId, List<Long> gameIds) {
    }

    /** A game's player-side assignment changed or the game was deleted. */
    public record GameChanged(long playerId, long gameId, boolean deleted) {
    }

    /** Stockfish analysis for a game was stored. */
    public record GameAnalyzed(long playerId, long gameId, long jobId) {
    }
}
