package com.checkmateai.scoresheet.template;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.checkmateai.common.error.ApiException;

/**
 * What a player can choose for a printable scoresheet. Missing values get defaults;
 * {@link #normalized()} checks the rest and returns a complete copy.
 */
public record TemplateConfig(String title, Integer moves, Integer columns, List<Field> fields, Boolean notes,
                             Boolean signatures, Boolean logo) {

    /** Without the logo setting (older saved templates): the logo is shown. */
    public TemplateConfig(String title, Integer moves, Integer columns, List<Field> fields, Boolean notes,
                          Boolean signatures) {
        this(title, moves, columns, fields, notes, signatures, null);
    }

    /** Header boxes that can be printed above the move table, in the order chosen. */
    public enum Field {
        EVENT("Event"), ROUND("Round"), BOARD("Board"), DATE("Date"), WHITE("White"), BLACK("Black"),
        WHITE_RATING("White rating"), BLACK_RATING("Black rating"), TIME_CONTROL("Time control"), RESULT("Result");

        private final String label;

        Field(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static final Set<Integer> MOVE_CHOICES = Set.of(40, 60, 80, 100);
    public static final int MAX_COLUMNS = 3;
    public static final int MAX_TITLE = 60;
    public static final String DEFAULT_TITLE = "Chess scoresheet";

    public static TemplateConfig defaults() {
        return new TemplateConfig(DEFAULT_TITLE, 60, 2,
                List.of(Field.EVENT, Field.DATE, Field.ROUND, Field.BOARD, Field.WHITE, Field.BLACK, Field.RESULT),
                false, true, true);
    }

    /** A complete, checked copy: defaults filled in, fields without repeats. */
    public TemplateConfig normalized() {
        TemplateConfig d = defaults();
        String t = title == null ? "" : title.strip().replaceAll("\\s+", " ");
        if (t.length() > MAX_TITLE) {
            throw ApiException.badRequest("INVALID_TEMPLATE", "The title can be at most " + MAX_TITLE + " characters.");
        }
        int m = moves == null ? d.moves() : moves;
        if (!MOVE_CHOICES.contains(m)) {
            throw ApiException.badRequest("INVALID_TEMPLATE", "Number of moves must be 40, 60, 80 or 100.");
        }
        int c = columns == null ? d.columns() : columns;
        if (c < 1 || c > MAX_COLUMNS) {
            throw ApiException.badRequest("INVALID_TEMPLATE", "Columns must be 1, 2 or 3.");
        }
        List<Field> f = fields == null ? d.fields() : new ArrayList<>(new LinkedHashSet<>(
                fields.stream().filter(java.util.Objects::nonNull).toList()));
        return new TemplateConfig(t.isEmpty() ? DEFAULT_TITLE : t, m, c, List.copyOf(f),
                notes == null ? d.notes() : notes, signatures == null ? d.signatures() : signatures,
                logo == null ? d.logo() : logo);
    }
}
