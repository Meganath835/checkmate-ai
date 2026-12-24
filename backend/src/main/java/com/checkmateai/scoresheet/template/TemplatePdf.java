package com.checkmateai.scoresheet.template;

import static com.checkmateai.scoresheet.template.TemplateLayout.MARGIN;
import static com.checkmateai.scoresheet.template.TemplateLayout.MARKER;
import static com.checkmateai.scoresheet.template.TemplateLayout.PAGE_H;
import static com.checkmateai.scoresheet.template.TemplateLayout.PAGE_W;
import static com.checkmateai.scoresheet.template.TemplateLayout.QR_SIZE;
import static com.checkmateai.scoresheet.template.TemplateLayout.QR_X;
import static com.checkmateai.scoresheet.template.TemplateLayout.QR_Y;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

/** Draws a {@link TemplateLayout} as a one-page A4 PDF. */
public final class TemplatePdf {

    /**
     * ArUco DICT_4X4_50 markers 0-3 (top-left, top-right, bottom-right, bottom-left): the 4x4 inner
     * bits row by row, 1 = white, as OpenCV's generateImageMarker draws them.
     */
    static final String[] MARKER_BITS = {
            "1011010100110010", "0000111110011010", "0011001100101101", "1001100101000110"};

    private static final PDType1Font REGULAR = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private static final PDType1Font BOLD = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

    private TemplatePdf() {
    }

    public static byte[] render(TemplateLayout layout) {
        try (PDDocument doc = new PDDocument()) {
            PDDocumentInformation info = doc.getDocumentInformation();
            info.setTitle(safe(BOLD, layout.config().title()));
            info.setCreator("Checkmate AI");
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                new Drawer(cs).draw(layout);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Characters the built-in PDF font can't show (outside Latin-1) become "?". */
    static String safe(PDType1Font font, String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                sb.append(ch);
            } catch (IOException | IllegalArgumentException e) {
                sb.append('?');
            }
            i += Character.charCount(cp);
        }
        return sb.toString();
    }

    /** Thin wrapper over the content stream that takes top-left based coordinates. */
    private record Drawer(PDPageContentStream cs) {

        void draw(TemplateLayout l) throws IOException {
            markers();
            qr(l.qrPayload());
            if (l.logo() != null) {
                logo(l.logo());
            }
            title(l);
            for (TemplateLayout.FieldBox f : l.fieldBoxes()) {
                labelledBox(f.box(), f.field().label());
            }
            table(l);
            if (l.notes() != null) {
                labelledBox(l.notes(), "Notes");
            }
            if (l.signatureY() > 0) {
                signatures(l.signatureY());
            }
            text(REGULAR, 7, 0.45f, centredX(REGULAR, 7, HINT), PAGE_H - MARGIN - 7, HINT);
        }

        static final String HINT = "When you photograph this sheet, keep the four corner squares and the QR code in the picture.";

        void markers() throws IOException {
            double[][] corners = {
                    {MARGIN, MARGIN}, {PAGE_W - MARGIN - MARKER, MARGIN},
                    {PAGE_W - MARGIN - MARKER, PAGE_H - MARGIN - MARKER}, {MARGIN, PAGE_H - MARGIN - MARKER}};
            double cell = MARKER / 6;
            for (int id = 0; id < 4; id++) {
                double x = corners[id][0];
                double y = corners[id][1];
                fill(0f, x, y, MARKER, MARKER);
                String bits = MARKER_BITS[id];
                for (int i = 0; i < 16; i++) {
                    if (bits.charAt(i) == '1') {
                        fill(1f, x + (1 + i % 4) * cell, y + (1 + i / 4) * cell, cell, cell);
                    }
                }
            }
        }

        void qr(String payload) throws IOException {
            BitMatrix m;
            try {
                m = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0,
                        Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 0));
            } catch (WriterException e) {
                throw new IllegalStateException("QR code could not be made", e);
            }
            double module = QR_SIZE / m.getWidth();
            cs.setNonStrokingColor(0f, 0f, 0f);
            for (int r = 0; r < m.getHeight(); r++) {
                for (int c = 0; c < m.getWidth(); c++) {
                    if (m.get(c, r)) {
                        // A hair wider than the module so neighbouring squares don't show seams.
                        cs.addRect((float) (QR_X + c * module), (float) (PAGE_H - QR_Y - (r + 1) * module),
                                (float) (module + 0.05), (float) (module + 0.05));
                    }
                }
            }
            cs.fill();
        }

        void title(TemplateLayout l) throws IOException {
            double left = l.titleLeft();
            double right = QR_X - 12;
            String title = safe(BOLD, l.config().title());
            float size = 18;
            while (size > 10 && width(BOLD, size, title) > right - left) {
                size -= 1;
            }
            text(BOLD, size, 0f, left, l.titleBaseline(), title);
            text(REGULAR, 8, 0.4f, left, l.titleBaseline() + 16,
                    "Write one move in each box. Scan it in Checkmate AI: Import, Scan scoresheet.");
        }

        /**
         * Placeholder logo: the Checkmate AI crown on a light tile, until a club can upload its own.
         * Points are fractions of the tile, top-left based.
         */
        void logo(TemplateLayout.Box b) throws IOException {
            fill(0.92f, b.x(), b.y(), b.w(), b.h());
            double[][] crown = {
                    {0.20, 0.68}, {0.15, 0.30}, {0.36, 0.48}, {0.50, 0.22}, {0.64, 0.48}, {0.85, 0.30}, {0.80, 0.68}};
            cs.setNonStrokingColor(0.15f, 0.15f, 0.15f);
            for (int i = 0; i < crown.length; i++) {
                float x = (float) (b.x() + crown[i][0] * b.w());
                float y = (float) (PAGE_H - (b.y() + crown[i][1] * b.h()));
                if (i == 0) {
                    cs.moveTo(x, y);
                } else {
                    cs.lineTo(x, y);
                }
            }
            cs.closePath();
            cs.fill();
            // The crown's band.
            fill(0.15f, b.x() + 0.20 * b.w(), b.y() + 0.74 * b.h(), 0.60 * b.w(), 0.08 * b.h());
        }

        void labelledBox(TemplateLayout.Box b, String label) throws IOException {
            stroke(0.65f, 0.6f, b.x(), b.y(), b.w(), b.h());
            text(REGULAR, 7, 0.45f, b.x() + 4, b.y() + 9, label);
        }

        void table(TemplateLayout l) throws IOException {
            for (TemplateLayout.Block b : l.blocks()) {
                int count = l.lastMove(b) - b.start() + 1;
                double blockBottom = l.rowTop() + count * l.rowHeight();
                // Column titles and the shaded move-number strip.
                fill(0.92f, b.x(), l.tableTop(), b.width(), l.rowTop() - l.tableTop());
                fill(0.9f, b.x(), l.rowTop(), TemplateLayout.NUMBER_W, blockBottom - l.rowTop());
                text(BOLD, 8, 0.25f, centred(BOLD, 8, b.whiteX(), b.cellWidth(), "White"), l.tableTop() + 11, "White");
                text(BOLD, 8, 0.25f, centred(BOLD, 8, b.blackX(), b.cellWidth(), "Black"), l.tableTop() + 11, "Black");
                for (int i = 0; i < count; i++) {
                    String num = String.valueOf(b.start() + i);
                    double baseline = l.rowTop() + i * l.rowHeight() + l.rowHeight() / 2 + 3;
                    text(REGULAR, 8, 0.3f, centred(REGULAR, 8, b.x(), TemplateLayout.NUMBER_W, num), baseline, num);
                }
                cs.setStrokingColor(0.55f, 0.55f, 0.55f);
                cs.setLineWidth(0.6f);
                for (int i = 0; i <= count; i++) {
                    line(b.x(), l.rowTop() + i * l.rowHeight(), b.x() + b.width(), l.rowTop() + i * l.rowHeight());
                }
                line(b.x(), l.tableTop(), b.x() + b.width(), l.tableTop());
                for (double x : new double[] {b.x(), b.whiteX(), b.blackX(), b.x() + b.width()}) {
                    line(x, l.tableTop(), x, blockBottom);
                }
                cs.stroke();
            }
        }

        void signatures(double y) throws IOException {
            double w = (TemplateLayout.CONTENT_W - 40) / 2;
            cs.setStrokingColor(0.5f, 0.5f, 0.5f);
            cs.setLineWidth(0.6f);
            line(MARGIN, y, MARGIN + w, y);
            line(MARGIN + w + 40, y, MARGIN + 2 * w + 40, y);
            cs.stroke();
            text(REGULAR, 7, 0.45f, MARGIN, y + 9, "White's signature");
            text(REGULAR, 7, 0.45f, MARGIN + w + 40, y + 9, "Black's signature");
        }

        // ---------------------------------------------------------------- primitives (top-left coordinates)

        void fill(float grey, double x, double y, double w, double h) throws IOException {
            cs.setNonStrokingColor(grey, grey, grey);
            cs.addRect((float) x, (float) (PAGE_H - y - h), (float) w, (float) h);
            cs.fill();
        }

        void stroke(float grey, float width, double x, double y, double w, double h) throws IOException {
            cs.setStrokingColor(grey, grey, grey);
            cs.setLineWidth(width);
            cs.addRect((float) x, (float) (PAGE_H - y - h), (float) w, (float) h);
            cs.stroke();
        }

        void line(double x0, double y0, double x1, double y1) throws IOException {
            cs.moveTo((float) x0, (float) (PAGE_H - y0));
            cs.lineTo((float) x1, (float) (PAGE_H - y1));
        }

        void text(PDType1Font font, float size, float grey, double x, double baseline, String s) throws IOException {
            cs.beginText();
            cs.setNonStrokingColor(grey, grey, grey);
            cs.setFont(font, size);
            cs.newLineAtOffset((float) x, (float) (PAGE_H - baseline));
            cs.showText(s);
            cs.endText();
        }

        static double width(PDType1Font font, float size, String s) throws IOException {
            return font.getStringWidth(s) / 1000 * size;
        }

        static double centred(PDType1Font font, float size, double x, double w, String s) throws IOException {
            return x + (w - width(font, size, s)) / 2;
        }

        static double centredX(PDType1Font font, float size, String s) throws IOException {
            return centred(font, size, 0, PAGE_W, s);
        }
    }
}
