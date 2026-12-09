package com.checkmateai.intelligence;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Point-in-time record of a pattern, written each time the profile is recomputed. */
@Entity
@Table(name = "weakness_snapshot")
public class WeaknessSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;
    @Column(name = "pattern_code", nullable = false)
    private String patternCode;
    @Column(nullable = false)
    private String title;
    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;
    @Column(name = "games_analyzed", nullable = false)
    private int gamesAnalyzed;
    @Column(nullable = false)
    private int occurrences;
    @Column(nullable = false)
    private int opportunities;
    @Column(nullable = false)
    private double rate;
    @Column(nullable = false)
    private String confidence;
    @Column(nullable = false)
    private String status;

    protected WeaknessSnapshot() {
    }

    public WeaknessSnapshot(long playerId, PatternDetector.Candidate c, int gamesAnalyzed, Instant at) {
        this.playerId = playerId;
        this.patternCode = c.code();
        this.title = c.title();
        this.computedAt = at;
        this.gamesAnalyzed = gamesAnalyzed;
        this.occurrences = c.occurrences();
        this.opportunities = c.opportunities();
        this.rate = c.rate();
        this.confidence = c.confidence().name();
        this.status = c.status().name();
    }

    public String getPatternCode() { return patternCode; }
    public String getTitle() { return title; }
    public Instant getComputedAt() { return computedAt; }
    public int getGamesAnalyzed() { return gamesAnalyzed; }
    public int getOccurrences() { return occurrences; }
    public int getOpportunities() { return opportunities; }
    public double getRate() { return rate; }
    public String getConfidence() { return confidence; }
    public String getStatus() { return status; }
}
