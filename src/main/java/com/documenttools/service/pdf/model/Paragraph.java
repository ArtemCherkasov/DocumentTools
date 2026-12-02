package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * Paragraph — a merged group of styled lines forming a logical paragraph,
 * with detected alignment and list-item flags.
 */
public record Paragraph(
        List<StyledLine> lines,
        TextAlignment alignment,
        float leftIndent,
        boolean isListItem,
        boolean isNumbered
) {}
