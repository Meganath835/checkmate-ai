package com.checkmateai.analysis;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Move classification thresholds, in win-probability points (0-100) lost by
 * the side that moved, compared with the engine's best move.
 */
@ConfigurationProperties(prefix = "checkmate.analysis")
public record AnalysisProperties(int defaultDepth, int minDepth, int maxDepth,
                                 double inaccuracyThreshold, double mistakeThreshold, double blunderThreshold,
                                 double criticalGap) {

    public int clampDepth(int requested) {
        return Math.max(minDepth, Math.min(maxDepth, requested));
    }
}
