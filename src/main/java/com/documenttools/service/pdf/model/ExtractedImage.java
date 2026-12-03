package com.documenttools.service.pdf.model;

/**
 * ExtractedImage — an image extracted from a PDF page, converted to PNG bytes,
 * with position and display size information for inline placement.
 */
public record ExtractedImage(
        byte[] pngBytes,
        int widthPx,
        int heightPx,
        float x,
        float y,
        float widthPt,
        float heightPt,
        int pageIndex
) {
    /** Legacy constructor without position info. */
    public ExtractedImage(byte[] pngBytes, int widthPx, int heightPx) {
        this(pngBytes, widthPx, heightPx, 0, 0, 0, 0, 0);
    }
}
