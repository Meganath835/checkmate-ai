package com.checkmateai.training;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "puzzle_attempt")
public class PuzzleAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "puzzle_id", nullable = false)
    private Long puzzleId;
    @Column(name = "player_id", nullable = false)
    private Long playerId;
    @Column(name = "attempted_at", nullable = false)
    private Instant attemptedAt = Instant.now();
    @Column(nullable = false)
    private boolean solved;
    @Column(nullable = false)
    private boolean revealed;
    @Column(nullable = false)
    private String moves = "";
    @Column(name = "time_ms")
    private Long timeMs;

    protected PuzzleAttempt() {
    }

    PuzzleAttempt(long puzzleId, long playerId, boolean solved, boolean revealed, String moves, Long timeMs) {
        this.puzzleId = puzzleId;
        this.playerId = playerId;
        this.solved = solved;
        this.revealed = revealed;
        this.moves = moves.length() > 80 ? moves.substring(0, 80) : moves;
        this.timeMs = timeMs;
    }

    public Long getPuzzleId() { return puzzleId; }
    public Instant getAttemptedAt() { return attemptedAt; }
    public boolean isSolved() { return solved; }
    public boolean isRevealed() { return revealed; }
    public Long getTimeMs() { return timeMs; }
}
