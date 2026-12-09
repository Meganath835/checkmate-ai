package com.checkmateai.intelligence;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Rule-based features of one analysed move by the player; the raw material for pattern detection. */
@Entity
@Table(name = "move_feature")
public class MoveFeature {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;
    @Column(name = "game_id", nullable = false)
    private Long gameId;
    @Column(name = "move_evaluation_id", nullable = false)
    private Long moveEvaluationId;
    @Column(nullable = false)
    private int ply;
    @Column(nullable = false)
    private String phase;
    @Column(nullable = false)
    private String piece;
    @Column(nullable = false)
    private String classification;
    @Column(name = "win_loss", nullable = false)
    private double winLoss;
    @Column(nullable = false)
    private String tags = "";
    @Column(name = "threat_piece")
    private String threatPiece;
    @Column(name = "faced_threat", nullable = false)
    private boolean facedThreat;
    @Column(name = "faced_threat_piece")
    private String facedThreatPiece;
    @Column(name = "clock_ms")
    private Long clockMs;
    @Column(name = "time_pressure")
    private Boolean timePressure;

    protected MoveFeature() {
    }

    public MoveFeature(long playerId, long gameId, long moveEvaluationId, int ply, MoveFeatureExtractor.Features f) {
        this.playerId = playerId;
        this.gameId = gameId;
        this.moveEvaluationId = moveEvaluationId;
        this.ply = ply;
        this.phase = f.phase().name();
        this.piece = f.piece().name();
        this.classification = f.classification().name();
        this.winLoss = f.winLoss();
        this.tags = f.tags().stream().map(Enum::name).sorted().collect(Collectors.joining(","));
        this.threatPiece = f.threatPiece() == null ? null : f.threatPiece().name();
        this.facedThreat = f.facedThreatPiece() != null;
        this.facedThreatPiece = f.facedThreatPiece() == null ? null : f.facedThreatPiece().name();
        this.clockMs = f.clockMs();
        this.timePressure = f.timePressure();
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public Long getGameId() { return gameId; }
    public Long getMoveEvaluationId() { return moveEvaluationId; }
    public int getPly() { return ply; }
    public String getPhase() { return phase; }
    public String getPiece() { return piece; }
    public String getClassification() { return classification; }
    public double getWinLoss() { return winLoss; }
    public String getThreatPiece() { return threatPiece; }
    public String getFacedThreatPiece() { return facedThreatPiece; }
    public Long getClockMs() { return clockMs; }
    public Boolean getTimePressure() { return timePressure; }

    public Set<WeaknessTag> tagSet() {
        if (tags == null || tags.isBlank()) {
            return EnumSet.noneOf(WeaknessTag.class);
        }
        return Arrays.stream(tags.split(",")).map(WeaknessTag::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(WeaknessTag.class)));
    }

    public String getTags() { return tags; }
}
