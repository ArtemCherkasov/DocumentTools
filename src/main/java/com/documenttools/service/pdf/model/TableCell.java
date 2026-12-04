package com.documenttools.service.pdf.model;

/**
 * TableCell — a single cell in a detected table, with text, styling, position,
 * and grid topology info (gridSpan and vMerge).
 */
public record TableCell(
        String text,
        String fontName,
        float fontSize,
        boolean bold,
        boolean italic,
        String color,
        float x,
        float width,
        float y,
        int gridSpan,
        String vMerge
) {
    /** Legacy constructor without position or grid info. */
    public TableCell(String text, String fontName, float fontSize,
                     boolean bold, boolean italic, String color) {
        this(text, fontName, fontSize, bold, italic, color, 0, 0, 0, 1, null);
    }

    /** Constructor without y or grid info. */
    public TableCell(String text, String fontName, float fontSize,
                     boolean bold, boolean italic, String color,
                     float x, float width) {
        this(text, fontName, fontSize, bold, italic, color, x, width, 0, 1, null);
    }

    /** Constructor without grid info. */
    public TableCell(String text, String fontName, float fontSize,
                     boolean bold, boolean italic, String color,
                     float x, float width, float y) {
        this(text, fontName, fontSize, bold, italic, color, x, width, y, 1, null);
    }
}
