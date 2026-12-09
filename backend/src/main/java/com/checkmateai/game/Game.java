package com.checkmateai.game;

import java.time.Instant;
import java.time.LocalDate;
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
@Table(name = "game")
public class Game {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "player_id", nullable = false)
    private Long playerId;

    @Column(name = "import_id")
    private Long importId;

    @Column(name = "white_name")
    private String whiteName;
    @Column(name = "black_name")
    private String blackName;
    @Column(name = "white_elo")
    private Integer whiteElo;
    @Column(name = "black_elo")
    private Integer blackElo;

    /** WHITE, BLACK or null when the player's side could not be determined. */
    @Column(name = "player_color")
    private String playerColor;

    @Column(nullable = false)
    private String result;

    @Column(name = "game_date")
    private LocalDate gameDate;
    @Column(name = "raw_date")
    private String rawDate;

    private String event;
    private String site;

    @Column(name = "time_control")
    private String timeControl;
    @Column(name = "base_time_seconds")
    private Integer baseTimeSeconds;
    @Column(name = "increment_seconds")
    private Integer incrementSeconds;

    private String eco;
    @Column(name = "opening_name")
    private String openingName;
    /** PGN when taken from headers, INFERRED when matched against the opening book. */
    @Column(name = "opening_source")
    private String openingSource;

    private String termination;

    @Column(name = "ply_count", nullable = false)
    private int plyCount;

    @Column(name = "has_clock_data", nullable = false)
    private boolean hasClockData;

    @Column(nullable = false, columnDefinition = "text")
    private String pgn;

    @Column(name = "dedup_hash", nullable = false)
    private String dedupHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @OneToMany(mappedBy = "game", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("ply")
    private List<GameMove> moves = new ArrayList<>();

    protected Game() {
    }

    public Game(Long playerId) {
        this.playerId = playerId;
    }

    public Long getId() { return id; }
    public Long getPlayerId() { return playerId; }
    public Long getImportId() { return importId; }
    public void setImportId(Long importId) { this.importId = importId; }
    public String getWhiteName() { return whiteName; }
    public void setWhiteName(String v) { this.whiteName = v; }
    public String getBlackName() { return blackName; }
    public void setBlackName(String v) { this.blackName = v; }
    public Integer getWhiteElo() { return whiteElo; }
    public void setWhiteElo(Integer v) { this.whiteElo = v; }
    public Integer getBlackElo() { return blackElo; }
    public void setBlackElo(Integer v) { this.blackElo = v; }
    public String getPlayerColor() { return playerColor; }
    public void setPlayerColor(String v) { this.playerColor = v; }
    public String getResult() { return result; }
    public void setResult(String v) { this.result = v; }
    public LocalDate getGameDate() { return gameDate; }
    public void setGameDate(LocalDate v) { this.gameDate = v; }
    public String getRawDate() { return rawDate; }
    public void setRawDate(String v) { this.rawDate = v; }
    public String getEvent() { return event; }
    public void setEvent(String v) { this.event = v; }
    public String getSite() { return site; }
    public void setSite(String v) { this.site = v; }
    public String getTimeControl() { return timeControl; }
    public void setTimeControl(String v) { this.timeControl = v; }
    public Integer getBaseTimeSeconds() { return baseTimeSeconds; }
    public void setBaseTimeSeconds(Integer v) { this.baseTimeSeconds = v; }
    public Integer getIncrementSeconds() { return incrementSeconds; }
    public void setIncrementSeconds(Integer v) { this.incrementSeconds = v; }
    public String getEco() { return eco; }
    public void setEco(String v) { this.eco = v; }
    public String getOpeningName() { return openingName; }
    public void setOpeningName(String v) { this.openingName = v; }
    public String getOpeningSource() { return openingSource; }
    public void setOpeningSource(String v) { this.openingSource = v; }
    public String getTermination() { return termination; }
    public void setTermination(String v) { this.termination = v; }
    public int getPlyCount() { return plyCount; }
    public void setPlyCount(int v) { this.plyCount = v; }
    public boolean isHasClockData() { return hasClockData; }
    public void setHasClockData(boolean v) { this.hasClockData = v; }
    public String getPgn() { return pgn; }
    public void setPgn(String v) { this.pgn = v; }
    public String getDedupHash() { return dedupHash; }
    public void setDedupHash(String v) { this.dedupHash = v; }
    public Instant getCreatedAt() { return createdAt; }
    public List<GameMove> getMoves() { return moves; }

    /** Player's outcome: WIN, LOSS, DRAW or UNKNOWN (unfinished game or unknown side). */
    public String outcome() {
        if (playerColor == null || result == null) {
            return "UNKNOWN";
        }
        return switch (result) {
            case "1-0" -> playerColor.equals("WHITE") ? "WIN" : "LOSS";
            case "0-1" -> playerColor.equals("BLACK") ? "WIN" : "LOSS";
            case "1/2-1/2" -> "DRAW";
            default -> "UNKNOWN";
        };
    }
}
