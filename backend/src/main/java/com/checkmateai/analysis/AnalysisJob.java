package com.checkmateai.analysis;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "analysis_job")
public class AnalysisJob {

    public enum Status { QUEUED, RUNNING, DONE, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;

    @Column(name = "game_id", nullable = false)
    private Long gameId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.QUEUED;

    @Column(nullable = false)
    private int depth;

    @Column(name = "progress_done", nullable = false)
    private int progressDone;

    @Column(name = "progress_total", nullable = false)
    private int progressTotal;

    @Column(columnDefinition = "text")
    private String error;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected AnalysisJob() {
    }

    public AnalysisJob(Long playerId, Long gameId, int depth) {
        this.playerId = playerId;
        this.gameId = gameId;
        this.depth = depth;
    }

    public void start(int totalPositions) {
        status = Status.RUNNING;
        startedAt = Instant.now();
        progressDone = 0;
        progressTotal = totalPositions;
        error = null;
    }

    public void succeed(String warning) {
        status = Status.DONE;
        finishedAt = Instant.now();
        progressDone = progressTotal;
        error = warning;
    }

    public void fail(String message) {
        status = Status.FAILED;
        finishedAt = Instant.now();
        error = message;
    }

    public void requeue() {
        status = Status.QUEUED;
        startedAt = null;
        progressDone = 0;
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public Long getGameId() { return gameId; }
    public Status getStatus() { return status; }
    public int getDepth() { return depth; }
    public int getProgressDone() { return progressDone; }
    public int getProgressTotal() { return progressTotal; }
    public String getError() { return error; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
}
