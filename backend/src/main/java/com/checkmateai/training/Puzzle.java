package com.checkmateai.training;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A training position taken from one of the player's own games and verified by Stockfish. */
@Entity
@Table(name = "puzzle")
public class Puzzle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;
    @Column(name = "game_id", nullable = false)
    private Long gameId;
    @Column(nullable = false)
    private int ply;
    @Column(nullable = false)
    private String fen;
    /** Solution line in UCI, alternating player move / opponent reply, always ending on a player move. */
    @Column(nullable = false)
    private String solution;
    @Column(name = "player_moves", nullable = false)
    private int playerMoves;
    /** TACTICAL or POSITIONAL. */
    @Column(nullable = false)
    private String theme;
    @Column(nullable = false)
    private String tags = "";
    @Column(nullable = false)
    private String phase;
    @Column(nullable = false)
    private String piece;
    @Column(name = "threat_piece")
    private String threatPiece;
    @Column(name = "source_classification", nullable = false)
    private String sourceClassification;
    @Column(name = "played_move_uci", nullable = false)
    private String playedMoveUci;
    @Column(name = "validated_depth", nullable = false)
    private int validatedDepth;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected Puzzle() {
    }

    Puzzle(long playerId, long gameId, int ply, String fen, List<String> solution, String theme, String tags,
           String phase, String piece, String threatPiece, String sourceClassification, String playedMoveUci,
           int validatedDepth) {
        this.playerId = playerId;
        this.gameId = gameId;
        this.ply = ply;
        this.fen = fen;
        this.solution = String.join(" ", solution);
        this.playerMoves = (solution.size() + 1) / 2;
        this.theme = theme;
        this.tags = tags;
        this.phase = phase;
        this.piece = piece;
        this.threatPiece = threatPiece;
        this.sourceClassification = sourceClassification;
        this.playedMoveUci = playedMoveUci;
        this.validatedDepth = validatedDepth;
    }

    public List<String> solutionMoves() {
        return Arrays.asList(solution.split(" "));
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public Long getGameId() { return gameId; }
    public int getPly() { return ply; }
    public String getFen() { return fen; }
    public int getPlayerMoves() { return playerMoves; }
    public String getTheme() { return theme; }
    public String getTags() { return tags; }
    public String getPhase() { return phase; }
    public String getPiece() { return piece; }
    public String getThreatPiece() { return threatPiece; }
    public String getSourceClassification() { return sourceClassification; }
    public String getPlayedMoveUci() { return playedMoveUci; }
    public int getValidatedDepth() { return validatedDepth; }
    public Instant getCreatedAt() { return createdAt; }
}
