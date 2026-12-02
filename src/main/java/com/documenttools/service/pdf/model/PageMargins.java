package com.documenttools.service.pdf.model;

/**
 * PageMargins — detected page margins in PDF points.
 */
public record PageMargins(float left, float right, float top, float bottom) {
    public float contentWidth() { return right - left; }
    public float contentHeight() { return bottom - top; }
}
