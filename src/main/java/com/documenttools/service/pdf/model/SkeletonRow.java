package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * SkeletonRow — one row in a table skeleton, describing the span pattern
 * (list of gridSpan values) and per-cell structural info without text.
 */
public record SkeletonRow(
        List<Integer> spans,
        List<SkeletonCell> cells,
        float y
) {}
