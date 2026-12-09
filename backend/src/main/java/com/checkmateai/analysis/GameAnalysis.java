package com.checkmateai.analysis;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

@Entity
@Table(name = "game_analysis")
public class GameAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "game_id", nullable = false, unique = true)
    private Long gameId;

    @Column(name = "engine_name", nullable = false)
    private String engineName;

    @Column(nullable = false)
    private int depth;

    @Column(name = "multi_pv", nullable = false)
    private int multiPv;

    @Column(name = "white_accuracy")
    private Double whiteAccuracy;

    @Column(name = "black_accuracy")
    private Double blackAccuracy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @OneToMany(mappedBy = "analysis", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("ply")
    private List<MoveEvaluation> evaluations = new ArrayList<>();

    protected GameAnalysis() {
    }

    public GameAnalysis(Long gameId, String engineName, int depth, int multiPv, Double whiteAccuracy,
                        Double blackAccuracy) {
        this.gameId = gameId;
        this.engineName = engineName;
        this.depth = depth;
        this.multiPv = multiPv;
        this.whiteAccuracy = whiteAccuracy;
        this.blackAccuracy = blackAccuracy;
    }

    public Long getId() { return id; }
    public Long getGameId() { return gameId; }
    public String getEngineName() { return engineName; }
    public int getDepth() { return depth; }
    public int getMultiPv() { return multiPv; }
    public Double getWhiteAccuracy() { return whiteAccuracy; }
    public Double getBlackAccuracy() { return blackAccuracy; }
    public Instant getCreatedAt() { return createdAt; }
    public List<MoveEvaluation> getEvaluations() { return evaluations; }
}
