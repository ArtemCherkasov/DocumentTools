package com.documenttools.service.pdf.model;

/**
 * TableCell — a single cell in a detected table, with text, styling, and position.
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
        float y
) {
    /** Legacy constructor without position (for backward compatibility). */
    public TableCell(String text, String fontName, float fontSize,
                     boolean bold, boolean italic, String color) {
        this(text, fontName, fontSize, bold, italic, color, 0, 0, 0);
    }

    /** Constructor without y (for backward compatibility). */
    public TableCell(String text, String fontName, float fontSize,
                     boolean bold, boolean italic, String color,
                     float x, float width) {
        this(text, fontName, fontSize, bold, italic, color, x, width, 0);
    }
}
