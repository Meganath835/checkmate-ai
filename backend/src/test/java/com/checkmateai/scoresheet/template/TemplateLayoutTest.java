package com.checkmateai.scoresheet.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.checkmateai.common.error.ApiException;
import com.checkmateai.scoresheet.template.TemplateConfig.Field;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

class TemplateLayoutTest {

    static TemplateConfig config(int moves, int columns, List<Field> fields, boolean notes, boolean signatures) {
        return new TemplateConfig("Riverside Club", moves, columns, fields, notes, signatures);
    }

    @Test
    void missingSettingsGetDefaults() {
        TemplateConfig c = new TemplateConfig(null, null, null, null, null, null).normalized();

        assertThat(c).isEqualTo(TemplateConfig.defaults());
        assertThat(c.title()).isEqualTo("Chess scoresheet");
    }

    @Test
    void repeatedFieldsAreDroppedAndTitleIsTidied() {
        TemplateConfig c = new TemplateConfig("  Club   night  ", 40, 2,
                java.util.Arrays.asList(Field.WHITE, null, Field.WHITE, Field.BLACK), false, false).normalized();

        assertThat(c.title()).isEqualTo("Club night");
        assertThat(c.fields()).containsExactly(Field.WHITE, Field.BLACK);
    }

    @Test
    void invalidChoicesAreRejected() {
        assertThatThrownBy(() -> config(50, 2, List.of(), false, false).normalized())
                .extracting("code").isEqualTo("INVALID_TEMPLATE");
        assertThatThrownBy(() -> config(60, 4, List.of(), false, false).normalized())
                .extracting("code").isEqualTo("INVALID_TEMPLATE");
        assertThatThrownBy(() -> new TemplateConfig("x".repeat(61), 60, 2, List.of(), false, false).normalized())
                .extracting("code").isEqualTo("INVALID_TEMPLATE");
    }

    @Test
    void defaultLayoutHasTwoBlocksOfThirtyRowsWithRoomToWrite() {
        TemplateLayout l = TemplateLayout.of(TemplateConfig.defaults());

        assertThat(l.rows()).isEqualTo(30);
        assertThat(l.blocks()).extracting(TemplateLayout.Block::start).containsExactly(1, 31);
        assertThat(l.rowHeight()).isBetween(TemplateLayout.MIN_ROW, TemplateLayout.MAX_ROW);
        // The table ends above the bottom corner markers.
        assertThat(l.rowTop() + l.rows() * l.rowHeight())
                .isLessThan(TemplateLayout.PAGE_H - TemplateLayout.MARGIN - TemplateLayout.MARKER);
    }

    @Test
    void layoutThatLeavesNoRoomToWriteIsRefusedWithAHelpfulMessage() {
        List<Field> all = List.of(Field.values());

        assertThatThrownBy(() -> TemplateLayout.of(config(80, 2, all, true, true)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("more columns")
                .extracting("code").isEqualTo("LAYOUT_TOO_TIGHT");
        // With three columns already, "more columns" is not suggested.
        assertThatThrownBy(() -> TemplateLayout.of(config(100, 3, all, true, true)))
                .hasMessageNotContaining("more columns");
        // The same 100 moves fit once the notes box is left out.
        assertThat(TemplateLayout.of(config(100, 3, all, false, true)).rows()).isEqualTo(34);
    }

    @Test
    void everyMoveChoiceFitsWithTheDefaultHeaderInSomeColumnCount() {
        for (int moves : TemplateConfig.MOVE_CHOICES) {
            boolean fits = false;
            for (int columns = 1; columns <= TemplateConfig.MAX_COLUMNS && !fits; columns++) {
                try {
                    TemplateLayout.of(new TemplateConfig("t", moves, columns, TemplateConfig.defaults().fields(), false, true));
                    fits = true;
                } catch (ApiException ignored) {
                    // try more columns
                }
            }
            assertThat(fits).as(moves + " moves").isTrue();
        }
    }

    @Test
    void qrPayloadDescribesEveryBlock() {
        TemplateLayout l = TemplateLayout.of(config(100, 3, List.of(Field.WHITE, Field.BLACK), false, false));

        assertThat(l.qrPayload())
                .startsWith("CMAI1;P595.3,841.9;K39.0,39.0,556.3,802.9;R34;")
                .contains(";M100;B1,", ";B35,", ";B69,");
        // The last block stops at move 100, not 102.
        assertThat(l.lastMove(l.blocks().get(2))).isEqualTo(100);
    }

    @Test
    void pdfHasTheTitleLabelsMoveNumbersAndAReadableQrCode() throws Exception {
        TemplateLayout l = TemplateLayout.of(new TemplateConfig("Riverside Club Open", 60, 2,
                List.of(Field.EVENT, Field.WHITE, Field.BLACK, Field.TIME_CONTROL), true, true));
        byte[] pdf = TemplatePdf.render(l);

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Riverside Club Open", "Time control", "Notes", "White's signature", "60");

            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(0, 150);
            int[] pixels = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
            var bitmap = new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(image.getWidth(), image.getHeight(), pixels)));
            assertThat(new QRCodeReader().decode(bitmap).getText()).isEqualTo(l.qrPayload());
        }
    }

    @Test
    void titleCharactersThePdfFontCannotShowBecomeQuestionMarks() {
        byte[] pdf = TemplatePdf.render(TemplateLayout.of(new TemplateConfig("Club ♞ Café", 40, 2, List.of(), false, false)));

        assertThat(pdf).isNotEmpty();
        assertThat(TemplatePdf.safe(new org.apache.pdfbox.pdmodel.font.PDType1Font(
                org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), "Club ♞ Café")).isEqualTo("Club ? Café");
    }
}
