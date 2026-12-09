package com.checkmateai.game;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "game_move")
public class GameMove {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "game_id")
    private Game game;

    @Column(nullable = false)
    private int ply;

    @Column(nullable = false)
    private String san;

    @Column(nullable = false)
    private String uci;

    @Column(name = "fen_before", nullable = false)
    private String fenBefore;

    @Column(name = "fen_after", nullable = false)
    private String fenAfter;

    /** Remaining clock time after this move, from a [%clk] comment; null if absent. */
    @Column(name = "clock_ms")
    private Long clockMs;

    protected GameMove() {
    }

    public GameMove(Game game, int ply, String san, String uci, String fenBefore, String fenAfter, Long clockMs) {
        this.game = game;
        this.ply = ply;
        this.san = san;
        this.uci = uci;
        this.fenBefore = fenBefore;
        this.fenAfter = fenAfter;
        this.clockMs = clockMs;
    }

    public Long getId() { return id; }
    public int getPly() { return ply; }
    public String getSan() { return san; }
    public String getUci() { return uci; }
    public String getFenBefore() { return fenBefore; }
    public String getFenAfter() { return fenAfter; }
    public Long getClockMs() { return clockMs; }

    /** WHITE for odd plies when the game starts with white to move. Derived from the FEN to support set-up positions. */
    public String color() {
        String[] parts = fenBefore.split(" ");
        return parts.length > 1 && parts[1].equals("b") ? "BLACK" : "WHITE";
    }
}
