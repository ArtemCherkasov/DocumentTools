package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * HeaderFooterBand — a repeating text band detected as a header or footer.
 * Applies to a range of pages.
 */
public record HeaderFooterBand(
        int startPage,
        int endPage,
        boolean isHeader,
        List<StyledLine> lines
) {}
