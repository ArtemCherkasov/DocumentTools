package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.Skeleton;
import com.documenttools.service.pdf.model.SkeletonCell;
import com.documenttools.service.pdf.model.SkeletonRow;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * TableSkeleton — extracts table topology (tblGrid + span patterns) from a
 * region of styled lines. The grid is the union of all vertical boundaries
 * across rows (clustered with tolerance). Each row slices the grid into
 * segments via gridSpan. No text content is filled — that stays in TableInferrer.
 */
public class TableSkeleton {

    private static final float X_TOLERANCE = 5.0f;
    private static final float GAP_THRESHOLD = 3.0f;
    private static final float ROW_GAP_THRESHOLD = 15.0f;
    private static final float MIN_COLUMN_WIDTH = 15.0f;

    public Skeleton build(List<StyledLine> region) {
        return build(region, List.of());
    }

    public Skeleton build(List<StyledLine> region, List<Float> initialBoundaries) {
        if (region == null || region.size() < 2) {
            return new Skeleton(List.of(), List.of(), Set.of(), false);
        }

        float leftEdge = Float.MAX_VALUE;
        float rightEdge = Float.MIN_VALUE;
        for (StyledLine line : region) {
            if (line.fragments().isEmpty()) continue;
            leftEdge = Math.min(leftEdge, line.startX());
            rightEdge = Math.max(rightEdge, line.endX());
        }
        if (leftEdge >= rightEdge) {
            return new Skeleton(List.of(), List.of(), Set.of(), false);
        }

        // Collect gap candidates: left-edge (nextStart) as primary vote.
        // Also collect right-edge (prevEnd) values for bilateral detection.
        List<float[]> candidates = new ArrayList<>(); // {nextStart, rowIndex}
        List<Float> rightEdges = new ArrayList<>();
        for (int ri = 0; ri < region.size(); ri++) {
            StyledLine line = region.get(ri);
            List<StyledFragment> frags = line.fragments();
            for (int k = 0; k < frags.size() - 1; k++) {
                float prevEnd = frags.get(k).x() + frags.get(k).width();
                float nextStart = frags.get(k + 1).x();
                float gap = nextStart - prevEnd;
                if (gap >= GAP_THRESHOLD) {
                    candidates.add(new float[]{nextStart, ri});
                    rightEdges.add(prevEnd);
                }
            }
        }

        // Cluster within X_TOLERANCE
        candidates.sort((a, b) -> Float.compare(a[0], b[0]));
        List<Cluster> clusters = new ArrayList<>();
        for (float[] cand : candidates) {
            if (!clusters.isEmpty() && cand[0] - clusters.get(clusters.size() - 1).minX <= X_TOLERANCE) {
                clusters.get(clusters.size() - 1).add(cand);
            } else {
                clusters.add(new Cluster(cand));
            }
        }

        // Validate: support >= 2, OR matches initial boundary.
        // Bilateral clusters (right-edge values near the left-edge cluster) are
        // "walls" — accept with lower support threshold (>= 1).
        List<Boundary> validated = new ArrayList<>();
        for (Cluster cluster : clusters) {
            float pos = cluster.median();
            int support = cluster.rowCount();
            boolean bilateral = false;
            for (float re : rightEdges) {
                if (Math.abs(re - pos) <= GAP_THRESHOLD + X_TOLERANCE) {
                    bilateral = true;
                    break;
                }
            }
            boolean isInitial = false;
            for (float ib : initialBoundaries) {
                if (Math.abs(ib - pos) <= X_TOLERANCE) { isInitial = true; break; }
            }
            boolean accepted = isInitial
                    || (support >= 2 && cluster.spread() <= X_TOLERANCE);
            if (accepted) {
                validated.add(new Boundary(pos, support, isInitial, bilateral));
            }
        }

        // Sort by position
        validated.sort((a, b) -> Float.compare(a.pos, b.pos));

        // Dependency merge: remove boundary if within 5pt of another with higher
        // support; tie-break by bilateral (wall > single-edge).
        List<Boundary> filtered = new ArrayList<>();
        for (Boundary b : validated) {
            boolean dependent = false;
            if (!b.isInitial) {
                for (Boundary other : validated) {
                    if (other == b) continue;
                    if (Math.abs(other.pos - b.pos) < 5.0f) {
                        if (other.support > b.support ||
                            (other.support == b.support && other.bilateral && !b.bilateral)) {
                            dependent = true;
                            break;
                        }
                    }
                }
            }
            if (!dependent) filtered.add(b);
        }

        // Build gridX
        List<Float> gridX = new ArrayList<>();
        gridX.add(leftEdge);
        for (Boundary b : filtered) {
            float prevX = gridX.get(gridX.size() - 1);
            if (b.isInitial || (b.pos - prevX >= MIN_COLUMN_WIDTH && rightEdge - b.pos >= MIN_COLUMN_WIDTH)) {
                gridX.add(b.pos);
            }
        }
        gridX.add(rightEdge);

        int gridColumnCount = gridX.size() - 1;

        // Slice each row
        List<SkeletonRow> skeletonRows = new ArrayList<>();
        Set<Integer> fullWidthRows = new HashSet<>();

        for (int ri = 0; ri < region.size(); ri++) {
            StyledLine line = region.get(ri);
            List<StyledFragment> frags = line.fragments();

            List<Integer> activeBoundaryIndices = new ArrayList<>();
            for (int gi = 1; gi < gridX.size() - 1; gi++) {
                float gridBoundary = gridX.get(gi);
                boolean active = false;
                for (int k = 0; k < frags.size() - 1; k++) {
                    float prevEnd = frags.get(k).x() + frags.get(k).width();
                    float nextStart = frags.get(k + 1).x();
                    float gap = nextStart - prevEnd;
                    if (gap >= ROW_GAP_THRESHOLD) {
                        if (Math.abs(nextStart - gridBoundary) <= X_TOLERANCE ||
                            Math.abs(prevEnd - gridBoundary) <= X_TOLERANCE) {
                            active = true;
                            break;
                        }
                    }
                }
                if (active) activeBoundaryIndices.add(gi);
            }

            // Heuristic: if a row has only 1 active boundary, it's likely a
            // full-width row with a coincidental gap — don't split.
            // Only applies when the grid has 3+ columns (complex tables).
            if (activeBoundaryIndices.size() == 1 && gridColumnCount > 2) {
                activeBoundaryIndices.clear();
            }

            List<SkeletonCell> cells = new ArrayList<>();
            List<Integer> spans = new ArrayList<>();

            if (activeBoundaryIndices.isEmpty()) {
                fullWidthRows.add(ri);
                cells.add(new SkeletonCell(0, gridColumnCount, gridColumnCount, true));
                spans.add(gridColumnCount);
            } else {
                int prevGi = 0;
                for (int gi : activeBoundaryIndices) {
                    cells.add(new SkeletonCell(prevGi, gi, gi - prevGi, true));
                    spans.add(gi - prevGi);
                    prevGi = gi;
                }
                cells.add(new SkeletonCell(prevGi, gridColumnCount, gridColumnCount - prevGi, true));
                spans.add(gridColumnCount - prevGi);
            }
            skeletonRows.add(new SkeletonRow(spans, cells, line.y()));
        }

        boolean hasNonTrivialRow = skeletonRows.stream()
                .anyMatch(r -> r.spans().size() > 1 ||
                        (r.spans().size() == 1 && r.spans().get(0) < gridColumnCount));
        boolean valid = gridX.size() >= 3 && skeletonRows.size() >= 2 && hasNonTrivialRow;

        return new Skeleton(gridX, skeletonRows, fullWidthRows, valid);
    }

    private static class Cluster {
        final List<float[]> members = new ArrayList<>();
        float minX = Float.MAX_VALUE;
        float maxX = Float.MIN_VALUE;
        final Set<Integer> rows = new HashSet<>();
        Cluster(float[] first) { add(first); }
        void add(float[] cand) {
            members.add(cand);
            minX = Math.min(minX, cand[0]);
            maxX = Math.max(maxX, cand[0]);
            rows.add((int) cand[1]);
        }
        float spread() { return maxX - minX; }
        float median() {
            List<float[]> sorted = new ArrayList<>(members);
            sorted.sort((a, b) -> Float.compare(a[0], b[0]));
            return sorted.get(sorted.size() / 2)[0];
        }
        int rowCount() { return rows.size(); }
    }

    private record Boundary(float pos, int support, boolean isInitial, boolean bilateral) {}

    /**
     * Check if a boundary at the given position creates a column width that
     * matches a width created by another cluster. This handles narrow columns
     * that appear in only 1 row (support == 1) but whose width is consistent
     * with other columns in the table.
     */
    private boolean matchesWidth(float pos, List<Cluster> clusters,
                                  float leftEdge, float rightEdge) {
        // Get all cluster positions
        List<Float> allPositions = new ArrayList<>();
        for (Cluster c : clusters) allPositions.add(c.median());
        Collections.sort(allPositions);

        // Find neighbors of pos
        float leftN = leftEdge, rightN = rightEdge;
        for (float p : allPositions) {
            if (p < pos - X_TOLERANCE && p > leftN) leftN = p;
            if (p > pos + X_TOLERANCE && p < rightN) rightN = p;
        }
        float width = Math.min(pos - leftN, rightN - pos);
        if (width <= 0) return false;

        // Check if any other boundary creates a similar width
        for (float p : allPositions) {
            if (Math.abs(p - pos) <= X_TOLERANCE) continue;
            float pL = leftEdge, pR = rightEdge;
            for (float p2 : allPositions) {
                if (p2 < p - X_TOLERANCE && p2 > pL) pL = p2;
                if (p2 > p + X_TOLERANCE && p2 < pR) pR = p2;
            }
            float otherWidth = Math.min(p - pL, pR - p);
            if (Math.abs(otherWidth - width) <= X_TOLERANCE) return true;
        }
        return false;
    }
}
