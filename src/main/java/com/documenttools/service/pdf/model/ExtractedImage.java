package com.documenttools.service.pdf.model;

/**
 * ExtractedImage — an image extracted from a PDF page, converted to PNG bytes.
 */
public record ExtractedImage(
        byte[] pngBytes,
        int widthPx,
        int heightPx
) {}
