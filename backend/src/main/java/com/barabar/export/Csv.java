package com.barabar.export;

/** Writing one CSV cell safely. Pure, so the escaping rules can be tested on their own. */
public final class Csv {

    private Csv() {
    }

    /**
     * A piece of text as a CSV cell.
     *
     * Text that people typed (a description, a name, a note) may begin with a character that a
     * spreadsheet treats as the start of a formula. Opened in Excel or Google Sheets, a cell
     * such as {@code =HYPERLINK(...)} would run. Such cells get a leading apostrophe, which
     * spreadsheets show as plain text. Then the usual CSV quoting applies: a cell containing a
     * comma, a quote or a line break is wrapped in quotes, with quotes inside it doubled.
     */
    public static String text(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String safe = startsLikeAFormula(value) ? "'" + value : value;
        boolean needsQuotes = safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0;
        return needsQuotes ? '"' + safe.replace("\"", "\"\"") + '"' : safe;
    }

    private static boolean startsLikeAFormula(String value) {
        char first = value.charAt(0);
        // Tab and carriage return are included because spreadsheets skip them before reading the cell.
        return first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r';
    }

    /** One line of cells that are already safe (numbers, dates, or the results of {@link #text}). */
    public static String line(String... cells) {
        return String.join(",", cells) + "\r\n";
    }
}
