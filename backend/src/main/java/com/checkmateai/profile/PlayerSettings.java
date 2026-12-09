package com.checkmateai.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "player_settings")
public class PlayerSettings {

    public enum ExplanationLevel { BEGINNER, INTERMEDIATE, ADVANCED }

    public enum CoachVerbosity { CONCISE, BALANCED, DETAILED }

    @Id
    @Column(name = "player_id")
    private Long playerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "explanation_level", nullable = false)
    private ExplanationLevel explanationLevel = ExplanationLevel.INTERMEDIATE;

    @Enumerated(EnumType.STRING)
    @Column(name = "coach_verbosity", nullable = false)
    private CoachVerbosity coachVerbosity = CoachVerbosity.BALANCED;

    @Column(name = "analysis_depth", nullable = false)
    private int analysisDepth = 16;

    @Column(name = "show_coordinates", nullable = false)
    private boolean showCoordinates = true;

    @Column(name = "auto_analyze", nullable = false)
    private boolean autoAnalyze = true;

    protected PlayerSettings() {
    }

    public PlayerSettings(Long playerId) {
        this.playerId = playerId;
    }

    public Long getPlayerId() { return playerId; }
    public ExplanationLevel getExplanationLevel() { return explanationLevel; }
    public void setExplanationLevel(ExplanationLevel v) { this.explanationLevel = v; }
    public CoachVerbosity getCoachVerbosity() { return coachVerbosity; }
    public void setCoachVerbosity(CoachVerbosity v) { this.coachVerbosity = v; }
    public int getAnalysisDepth() { return analysisDepth; }
    public void setAnalysisDepth(int v) { this.analysisDepth = v; }
    public boolean isShowCoordinates() { return showCoordinates; }
    public void setShowCoordinates(boolean v) { this.showCoordinates = v; }
    public boolean isAutoAnalyze() { return autoAnalyze; }
    public void setAutoAnalyze(boolean v) { this.autoAnalyze = v; }
}
