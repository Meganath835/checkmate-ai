package com.checkmateai.intelligence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Links a weakness pattern to a specific move (game + ply) that supports it. */
@Entity
@Table(name = "weakness_evidence")
public class WeaknessEvidence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "pattern_id", nullable = false)
    private Long patternId;
    @Column(name = "move_feature_id", nullable = false)
    private Long moveFeatureId;
    @Column(name = "game_id", nullable = false)
    private Long gameId;
    @Column(nullable = false)
    private int ply;

    protected WeaknessEvidence() {
    }

    public WeaknessEvidence(Long patternId, Long moveFeatureId, Long gameId, int ply) {
        this.patternId = patternId;
        this.moveFeatureId = moveFeatureId;
        this.gameId = gameId;
        this.ply = ply;
    }

    public Long getPatternId() { return patternId; }
    public Long getMoveFeatureId() { return moveFeatureId; }
    public Long getGameId() { return gameId; }
    public int getPly() { return ply; }
}
