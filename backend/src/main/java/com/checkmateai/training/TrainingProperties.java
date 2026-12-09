package com.checkmateai.training;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Puzzle suitability rules.
 *
 * @param verifyDepthBonus        extra depth used to re-verify a candidate before it becomes a puzzle
 * @param uniquenessGap           minimum win% gap between the best and second-best move (only one good answer)
 * @param minBestWin              the best move must keep at least this win% for the player (position not already lost)
 * @param maxSolutionPlayerMoves  maximum number of player moves in a solution line
 */
@ConfigurationProperties(prefix = "checkmate.training")
public record TrainingProperties(int verifyDepthBonus, double uniquenessGap, double minBestWin,
                                 int maxSolutionPlayerMoves) {
}
