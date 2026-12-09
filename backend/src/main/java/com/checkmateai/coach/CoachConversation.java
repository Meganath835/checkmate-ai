package com.checkmateai.coach;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "coach_conversation")
public class CoachConversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;
    @Column(name = "game_id")
    private Long gameId;
    @Column(nullable = false)
    private String title;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected CoachConversation() {
    }

    CoachConversation(Long playerId, Long gameId, String title) {
        this.playerId = playerId;
        this.gameId = gameId;
        this.title = title;
    }

    void touch() {
        updatedAt = Instant.now();
    }

    void setTitle(String title) {
        this.title = title;
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public Long getGameId() { return gameId; }
    public String getTitle() { return title; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
