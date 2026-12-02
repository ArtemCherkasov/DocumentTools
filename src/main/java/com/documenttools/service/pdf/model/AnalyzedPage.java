package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * AnalyzedPage — the result of layout analysis for a single page.
 * headerLines/footerLines are populated in Phase 2.
 */
public record AnalyzedPage(
        int pageIndex,
        PageMargins margins,
        List<StyledLine> headerLines,
        List<StyledLine> footerLines,
        List<ContentBlock> content
) {}
