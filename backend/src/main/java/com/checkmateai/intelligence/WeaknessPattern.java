package com.checkmateai.intelligence;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "weakness_pattern")
public class WeaknessPattern {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;
    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String category;
    @Column(nullable = false)
    private String title;
    @Column(nullable = false, columnDefinition = "text")
    private String description;
    private String phase;
    private String piece;
    @Column(nullable = false)
    private int occurrences;
    @Column(name = "distinct_games", nullable = false)
    private int distinctGames;
    @Column(nullable = false)
    private int opportunities;
    @Column(nullable = false)
    private double rate;
    @Column(name = "baseline_rate")
    private Double baselineRate;
    @Column(nullable = false)
    private String confidence;
    @Column(nullable = false)
    private String status;
    @Column(name = "first_seen_game_id")
    private Long firstSeenGameId;
    @Column(name = "first_seen_date")
    private LocalDate firstSeenDate;
    @Column(name = "last_seen_game_id")
    private Long lastSeenGameId;
    @Column(name = "last_seen_date")
    private LocalDate lastSeenDate;
    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected WeaknessPattern() {
    }

    public WeaknessPattern(long playerId, String code) {
        this.playerId = playerId;
        this.code = code;
    }

    void apply(PatternDetector.Candidate c, Long firstGame, LocalDate firstDate, Long lastGame, LocalDate lastDate) {
        this.category = c.category();
        this.title = c.title();
        this.description = c.description();
        this.phase = c.phase() == null ? null : c.phase().name();
        this.piece = c.piece() == null ? null : c.piece().name();
        this.occurrences = c.occurrences();
        this.distinctGames = c.distinctGames();
        this.opportunities = c.opportunities();
        this.rate = c.rate();
        this.baselineRate = c.baselineRate();
        this.confidence = c.confidence().name();
        this.status = c.status().name();
        this.firstSeenGameId = firstGame;
        this.firstSeenDate = firstDate;
        this.lastSeenGameId = lastGame;
        this.lastSeenDate = lastDate;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public String getCode() { return code; }
    public String getCategory() { return category; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getPhase() { return phase; }
    public String getPiece() { return piece; }
    public int getOccurrences() { return occurrences; }
    public int getDistinctGames() { return distinctGames; }
    public int getOpportunities() { return opportunities; }
    public double getRate() { return rate; }
    public Double getBaselineRate() { return baselineRate; }
    public String getConfidence() { return confidence; }
    public String getStatus() { return status; }
    public Long getFirstSeenGameId() { return firstSeenGameId; }
    public LocalDate getFirstSeenDate() { return firstSeenDate; }
    public Long getLastSeenGameId() { return lastSeenGameId; }
    public LocalDate getLastSeenDate() { return lastSeenDate; }
    public Instant getDetectedAt() { return detectedAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
