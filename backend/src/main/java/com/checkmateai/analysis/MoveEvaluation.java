package com.checkmateai.analysis;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Stockfish result for one played move. Scores are from White's point of
 * view; "before" is the position before the move (best play), "after" the
 * position after the move actually played.
 */
@Entity
@Table(name = "move_evaluation")
public class MoveEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analysis_id")
    private GameAnalysis analysis;

    @Column(nullable = false)
    private int ply;

    @Column(nullable = false)
    private String color;

    @Column(name = "eval_before_cp")
    private Integer evalBeforeCp;
    @Column(name = "mate_before")
    private Integer mateBefore;
    @Column(name = "eval_after_cp")
    private Integer evalAfterCp;
    @Column(name = "mate_after")
    private Integer mateAfter;

    @Column(name = "best_move_uci")
    private String bestMoveUci;
    /** Engine principal variation from the position before the move, UCI moves separated by spaces. */
    @Column(name = "best_line")
    private String bestLine;

    @Column(name = "second_move_uci")
    private String secondMoveUci;
    @Column(name = "second_eval_cp")
    private Integer secondEvalCp;
    @Column(name = "second_mate")
    private Integer secondMate;

    /**
     * Top engine lines from the position before the move (MultiPV), White's point of view.
     * Encoded as "cp;mate;uci uci ..." per line, lines separated by "|". Null for analyses made before V3.
     */
    @Column(name = "engine_lines")
    private String engineLines;

    @Column(name = "win_before", nullable = false)
    private double winBefore;
    @Column(name = "win_after", nullable = false)
    private double winAfter;
    @Column(name = "win_loss", nullable = false)
    private double winLoss;
    @Column(nullable = false)
    private double accuracy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Classification classification;

    @Column(nullable = false)
    private boolean critical;

    protected MoveEvaluation() {
    }

    MoveEvaluation(GameAnalysis analysis, GameAnalyzer.MoveResult r) {
        this.analysis = analysis;
        this.ply = r.ply();
        this.color = r.color();
        this.evalBeforeCp = r.before().cp();
        this.mateBefore = r.before().mate();
        this.evalAfterCp = r.after().cp();
        this.mateAfter = r.after().mate();
        this.bestMoveUci = r.before().bestMove();
        this.bestLine = String.join(" ", r.before().bestLine());
        this.secondMoveUci = r.before().secondMove();
        this.secondEvalCp = r.before().secondCp();
        this.secondMate = r.before().secondMate();
        this.engineLines = encodeLines(r.before().lines());
        this.winBefore = r.winBefore();
        this.winAfter = r.winAfter();
        this.winLoss = r.winLoss();
        this.accuracy = r.accuracy();
        this.classification = r.classification();
        this.critical = r.critical();
    }

    public Long getId() { return id; }
    public GameAnalysis getAnalysis() { return analysis; }
    public int getPly() { return ply; }
    public String getColor() { return color; }
    public Integer getEvalBeforeCp() { return evalBeforeCp; }
    public Integer getMateBefore() { return mateBefore; }
    public Integer getEvalAfterCp() { return evalAfterCp; }
    public Integer getMateAfter() { return mateAfter; }
    public String getBestMoveUci() { return bestMoveUci; }
    public String getBestLine() { return bestLine; }
    public String getSecondMoveUci() { return secondMoveUci; }
    public Integer getSecondEvalCp() { return secondEvalCp; }
    public Integer getSecondMate() { return secondMate; }
    public List<GameAnalyzer.EngineLine> getEngineLines() { return decodeLines(engineLines); }
    public double getWinBefore() { return winBefore; }
    public double getWinAfter() { return winAfter; }
    public double getWinLoss() { return winLoss; }
    public double getAccuracy() { return accuracy; }
    public Classification getClassification() { return classification; }
    public boolean isCritical() { return critical; }

    static String encodeLines(List<GameAnalyzer.EngineLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (GameAnalyzer.EngineLine l : lines) {
            if (!sb.isEmpty()) {
                sb.append('|');
            }
            sb.append(l.cp() == null ? "" : l.cp()).append(';')
                    .append(l.mate() == null ? "" : l.mate()).append(';')
                    .append(String.join(" ", l.pv()));
        }
        return sb.toString();
    }

    static List<GameAnalyzer.EngineLine> decodeLines(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return List.of();
        }
        List<GameAnalyzer.EngineLine> out = new ArrayList<>();
        for (String part : encoded.split("\\|")) {
            String[] f = part.split(";", -1);
            if (f.length != 3 || f[2].isBlank()) {
                continue;
            }
            out.add(new GameAnalyzer.EngineLine(f[0].isEmpty() ? null : Integer.valueOf(f[0]),
                    f[1].isEmpty() ? null : Integer.valueOf(f[1]), List.of(f[2].trim().split(" "))));
        }
        return out;
    }
}
