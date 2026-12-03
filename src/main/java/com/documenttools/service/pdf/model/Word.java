package com.documenttools.service.pdf.model;

/**
 * Word — a single word extracted from a PDF with full positional and
 * formatting attributes. Y is top-down (YDirAdj in PDFBox 3.x, origin at top-left).
 */
public record Word(
        int pageIndex,
        float x,
        float y,
        float width,
        float height,
        String text,
        String rawFontName,
        float fontSize,
        boolean bold,
        boolean italic,
        String color
) {}
