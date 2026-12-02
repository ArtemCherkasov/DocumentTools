package com.documenttools.service.pdf.model;

/**
 * Hyperlink — a link annotation extracted from a PDF page.
 */
public record Hyperlink(int pageIndex, float x, float y, float width, float height, String uri) {}
