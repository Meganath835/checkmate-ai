package com.checkmateai.scoresheet.template;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.http.HttpStatus;

import com.checkmateai.common.error.ApiException;

/**
 * Where everything goes on an A4 page, in PDF points measured from the TOP-left corner.
 * The PDF is drawn from this, and the QR code on the page carries the parts the reader
 * needs (corner marker centres and the move boxes), so reading never re-derives the layout.
 */
public record TemplateLayout(TemplateConfig config, double titleBaseline, List<FieldBox> fieldBoxes,
                             double tableTop, double rowTop, double rowHeight, int rows, List<Block> blocks,
                             Box notes, double signatureY, Box logo, double titleLeft) {

    public static final double PAGE_W = 595.28;
    public static final double PAGE_H = 841.89;
    public static final double MARGIN = 28;
    /** Corner marker (ArUco 4x4, ids 0-3 clockwise from top-left) side length. */
    public static final double MARKER = 22;
    public static final double QR_SIZE = 62;
    public static final double QR_X = PAGE_W - MARGIN - MARKER - 12 - QR_SIZE;
    public static final double QR_Y = MARGIN;
    /** Logo box at the top left, beside the corner marker (the Checkmate AI crown as a placeholder). */
    public static final double LOGO_SIZE = 48;
    public static final double LOGO_X = MARGIN + MARKER + 12;
    public static final double LOGO_Y = MARGIN + 2;
    /** Smallest row that still leaves room to write a move by hand (about 5 mm). */
    public static final double MIN_ROW = 14;
    public static final double MAX_ROW = 24;

    static final double CONTENT_L = MARGIN;
    static final double CONTENT_W = PAGE_W - 2 * MARGIN;
    static final int FIELDS_PER_ROW = 3;
    static final double FIELD_H = 26;
    static final double FIELD_GAP = 6;
    static final double COLUMN_TITLE_H = 16;
    static final double BLOCK_GAP = 10;
    static final double NUMBER_W = 22;
    static final double NOTES_H = 64;
    static final double SIGNATURES_H = 34;

    public record Box(double x, double y, double w, double h) {
    }

    public record FieldBox(TemplateConfig.Field field, Box box) {
    }

    /** One numbered column of the move table: move numbers start..start+rows-1. */
    public record Block(int start, double x, double width, double whiteX, double blackX, double cellWidth) {
    }

    public static TemplateLayout of(TemplateConfig raw) {
        TemplateConfig c = raw.normalized();

        double y = QR_Y + QR_SIZE + 12;
        List<FieldBox> fieldBoxes = new ArrayList<>();
        double fieldW = (CONTENT_W - 2 * 10) / FIELDS_PER_ROW;
        for (int i = 0; i < c.fields().size(); i++) {
            double fx = CONTENT_L + (i % FIELDS_PER_ROW) * (fieldW + 10);
            double fy = y + (i / FIELDS_PER_ROW) * (FIELD_H + FIELD_GAP);
            fieldBoxes.add(new FieldBox(c.fields().get(i), new Box(fx, fy, fieldW, FIELD_H)));
        }
        y += Math.ceil(c.fields().size() / (double) FIELDS_PER_ROW) * (FIELD_H + FIELD_GAP);

        double tableTop = y + 4;
        double rowTop = tableTop + COLUMN_TITLE_H;

        double bottom = PAGE_H - MARGIN - MARKER - 10;
        double signatureY = -1;
        if (c.signatures()) {
            signatureY = bottom - 8;
            bottom -= SIGNATURES_H;
        }
        Box notes = null;
        if (c.notes()) {
            notes = new Box(CONTENT_L, bottom - NOTES_H, CONTENT_W, NOTES_H);
            bottom -= NOTES_H + 8;
        }

        int rows = (int) Math.ceil(c.moves() / (double) c.columns());
        double available = bottom - 6 - rowTop;
        double rowHeight = Math.floor(Math.min(MAX_ROW, available / rows) * 10) / 10;
        if (rowHeight < MIN_ROW) {
            List<String> tips = new ArrayList<>();
            if (c.columns() < TemplateConfig.MAX_COLUMNS) {
                tips.add("more columns");
            }
            tips.add("fewer moves");
            if (!c.fields().isEmpty() || c.notes() || c.signatures()) {
                tips.add("fewer header boxes, notes or signatures");
            }
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "LAYOUT_TOO_TIGHT",
                    "%d moves in %d column%s don't fit on one page with room to write. Try %s."
                            .formatted(c.moves(), c.columns(), c.columns() == 1 ? "" : "s", String.join(", or ", tips)));
        }

        List<Block> blocks = new ArrayList<>();
        double blockW = (CONTENT_W - (c.columns() - 1) * BLOCK_GAP) / c.columns();
        for (int b = 0; b < c.columns(); b++) {
            double bx = CONTENT_L + b * (blockW + BLOCK_GAP);
            double cellW = (blockW - NUMBER_W) / 2;
            blocks.add(new Block(b * rows + 1, bx, blockW, bx + NUMBER_W, bx + NUMBER_W + cellW, cellW));
        }
        Box logo = c.logo() ? new Box(LOGO_X, LOGO_Y, LOGO_SIZE, LOGO_SIZE) : null;
        double titleLeft = logo != null ? LOGO_X + LOGO_SIZE + 12 : MARGIN + MARKER + 12;
        return new TemplateLayout(c, MARGIN + 20, fieldBoxes, tableTop, rowTop, rowHeight, rows, blocks, notes,
                signatureY, logo, titleLeft);
    }

    /** Last move number printed in a block (the final block may be shorter). */
    public int lastMove(Block b) {
        return Math.min(config.moves(), b.start() + rows - 1);
    }

    /**
     * What the QR code says, e.g. {@code CMAI1;P595.3,841.9;K39.0,39.0,556.3,802.9;R30;Y248.0;H16.4;B1,50.0,174.6,124.6;...}:
     * page size, corner marker centres (left x, top y, right x, bottom y), rows per block, first row top,
     * row height, then per block the first move number, White box x, Black box x and box width.
     */
    public String qrPayload() {
        StringBuilder sb = new StringBuilder("CMAI1");
        sb.append(";P").append(n(PAGE_W)).append(',').append(n(PAGE_H));
        double half = MARKER / 2;
        sb.append(";K").append(n(MARGIN + half)).append(',').append(n(MARGIN + half)).append(',')
                .append(n(PAGE_W - MARGIN - half)).append(',').append(n(PAGE_H - MARGIN - half));
        sb.append(";R").append(rows).append(";Y").append(n(rowTop)).append(";H").append(n(rowHeight));
        sb.append(";M").append(config.moves());
        for (Block b : blocks) {
            sb.append(";B").append(b.start()).append(',').append(n(b.whiteX())).append(',')
                    .append(n(b.blackX())).append(',').append(n(b.cellWidth()));
        }
        return sb.toString();
    }

    private static String n(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
