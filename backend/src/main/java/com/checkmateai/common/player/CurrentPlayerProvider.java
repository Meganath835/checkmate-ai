package com.checkmateai.common.player;

/**
 * Resolves the player on whose behalf the current request runs.
 *
 * <p>Only controllers call this. Services always receive an explicit
 * {@code playerId}, so introducing authentication later means providing a
 * different implementation (e.g. one backed by the security context) without
 * touching analysis, intelligence, coaching or training logic.
 */
public interface CurrentPlayerProvider {

    long currentPlayerId();
}
