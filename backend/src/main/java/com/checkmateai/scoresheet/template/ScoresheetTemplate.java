package com.checkmateai.scoresheet.template;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A player's saved scoresheet template; the layout settings are stored as JSON. */
@Entity
@Table(name = "scoresheet_template")
public class ScoresheetTemplate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String config;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected ScoresheetTemplate() {
    }

    ScoresheetTemplate(Long playerId, String name, String config) {
        this.playerId = playerId;
        this.name = name;
        this.config = config;
    }

    void update(String name, String config) {
        this.name = name;
        this.config = config;
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public String getName() { return name; }
    public String getConfig() { return config; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}

interface ScoresheetTemplateRepository extends JpaRepository<ScoresheetTemplate, Long> {

    List<ScoresheetTemplate> findByPlayerIdOrderByUpdatedAtDesc(Long playerId);

    Optional<ScoresheetTemplate> findByIdAndPlayerId(Long id, Long playerId);

    long countByPlayerId(Long playerId);
}
