package com.checkmateai.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** A chess username the player uses on external platforms; used to detect the player's side in imported PGNs. */
@Entity
@Table(name = "player_alias")
public class PlayerAlias {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "player_id")
    private PlayerProfile player;

    @Column(nullable = false)
    private String username;

    protected PlayerAlias() {
    }

    public PlayerAlias(PlayerProfile player, String username) {
        this.player = player;
        this.username = username;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
}
