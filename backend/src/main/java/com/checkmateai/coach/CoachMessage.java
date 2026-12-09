package com.checkmateai.coach;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "coach_message")
public class CoachMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversation_id", nullable = false)
    private Long conversationId;
    /** "user" or "assistant". */
    @Column(nullable = false)
    private String role;
    @Column(nullable = false, columnDefinition = "text")
    private String content;
    @Column(name = "focus_ply")
    private Integer focusPly;
    private String model;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected CoachMessage() {
    }

    CoachMessage(Long conversationId, String role, String content, Integer focusPly, String model) {
        this.conversationId = conversationId;
        this.role = role;
        this.content = content;
        this.focusPly = focusPly;
        this.model = model;
    }

    public Long getId() { return id; }
    public Long getConversationId() { return conversationId; }
    public String getRole() { return role; }
    public String getContent() { return content; }
    public Integer getFocusPly() { return focusPly; }
    public String getModel() { return model; }
    public Instant getCreatedAt() { return createdAt; }
}
