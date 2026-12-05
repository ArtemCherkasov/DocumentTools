package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * PageSegments — vertical and horizontal line segments extracted from a PDF
 * page's content stream (vector paths). Used by LineBasedTableDetector to
 * build table skeletons directly from drawn borders.
 */
public record PageSegments(
        int pageIndex,
        List<VerticalSegment> verticals,
        List<HorizontalSegment> horizontals
) {
    /** A vertical line segment at X position spanning Y range [y0, y1]. */
    public record VerticalSegment(float x, float y0, float y1, int count) {}

    /** A horizontal line segment at Y position spanning X range [x0, x1]. */
    public record HorizontalSegment(float y, float x0, float x1, int count) {}

    /** True when enough vector lines exist to attempt lattice table detection. */
    public boolean hasTableLines() {
        return verticals.size() >= 4 && horizontals.size() >= 3;
    }

    public static PageSegments empty(int pageIndex) {
        return new PageSegments(pageIndex, List.of(), List.of());
    }
}
