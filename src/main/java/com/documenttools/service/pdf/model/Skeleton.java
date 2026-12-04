package com.documenttools.service.pdf.model;

import java.util.List;
import java.util.Set;

/**
 * Skeleton — the topology of a detected table: grid column boundaries
 * (union of all vertical boundaries across rows), per-row span patterns,
 * full-width row indices, and validity flag. No text content.
 */
public record Skeleton(
        List<Float> gridX,
        List<SkeletonRow> rows,
        Set<Integer> fullWidthRows,
        boolean valid
) {}
