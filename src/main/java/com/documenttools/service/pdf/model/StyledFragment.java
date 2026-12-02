package com.documenttools.service.pdf.model;

/**
 * StyledFragment — a run of text with uniform formatting extracted from a PDF.
 * color is a hex RGB string like "000000" (black) or "E32636" (red).
 * x and width capture the fragment's position on the page (in PDF points).
 */
public record StyledFragment(
        String text,
        String fontName,
        float fontSize,
        boolean bold,
        boolean italic,
        String color,
        float x,
        float width
) {}
