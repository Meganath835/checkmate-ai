package com.checkmateai.game;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "pgn_import")
public class PgnImport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    @Column(name = "games_found", nullable = false)
    private int gamesFound;
    @Column(name = "games_imported", nullable = false)
    private int gamesImported;
    @Column(nullable = false)
    private int duplicates;
    @Column(nullable = false)
    private int failed;

    @Column(name = "error_summary", columnDefinition = "text")
    private String errorSummary;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected PgnImport() {
    }

    public PgnImport(Long playerId, String fileName) {
        this.playerId = playerId;
        this.fileName = fileName;
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public String getFileName() { return fileName; }
    public int getGamesFound() { return gamesFound; }
    public int getGamesImported() { return gamesImported; }
    public int getDuplicates() { return duplicates; }
    public int getFailed() { return failed; }
    public String getErrorSummary() { return errorSummary; }
    public Instant getCreatedAt() { return createdAt; }

    public void record(int found, int imported, int duplicates, int failed, String errorSummary) {
        this.gamesFound = found;
        this.gamesImported = imported;
        this.duplicates = duplicates;
        this.failed = failed;
        this.errorSummary = errorSummary;
    }
}
