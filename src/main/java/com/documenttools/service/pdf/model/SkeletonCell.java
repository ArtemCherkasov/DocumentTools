package com.documenttools.service.pdf.model;

/**
 * SkeletonCell — one cell in a skeleton row, describing its position
 * within the grid without any text content.
 */
public record SkeletonCell(
        int startCol,
        int endCol,
        int gridSpan,
        boolean empty
) {}
