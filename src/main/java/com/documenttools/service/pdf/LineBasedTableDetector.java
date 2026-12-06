package com.documenttools.service.pdf;

import com.documenttools.service.pdf.layout.MarkerSplitter;
import com.documenttools.service.pdf.layout.ParagraphMerger;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.PageSegments;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TableCell;
import com.documenttools.service.pdf.model.TableData;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * LineBasedTableDetector — builds tables from vector line segments extracted
 * from the PDF content stream. Identifies separate table regions from
 * horizontal lines, then for each region uses only the verticals active in
 * that Y range as column boundaries. Row boundaries come from horizontal
 * grid lines (intervals between consecutive horizontals). Cell spans are
 * determined by which verticals are active at each row's Y position.
 */
public class LineBasedTableDetector {

    private static final float COL_CLUSTER_TOLERANCE = 3.0f;
    private static final float ROW_Y_TOLERANCE = 3.0f;
    private static final float ZONE_ROW_TOLERANCE = 5.0f;
    private static final float HORIZONTAL_COVERAGE = 0.5f;
    private static final float MIN_TABLE_WIDTH = 50.0f;
    private static final int MIN_TABLE_ROWS = 2;
    private static final float DOUBLE_BORDER_TOLERANCE = 3.0f;
    private static final float TABLE_GAP_THRESHOLD = 150.0f;
    private static final float MIN_BAND_HEIGHT = 10.0f;
    private static final float VSPAN_MIN_FRACTION = 0.35f;
    private static final float COL_MERGE_SECONDARY = 8.0f;

    private final ParagraphMerger merger = new ParagraphMerger();

    public List<ContentBlock> detectTables(PageSegments segments,
                                            List<StyledLine> lines,
                                            ColumnRegion column) {
        if (segments == null || !segments.hasTableLines()) return null;

        List<TableRegion> regions = identifyTableRegions(segments);
        if (regions.isEmpty()) return null;

        List<ContentBlock> result = new ArrayList<>();
        int lineIdx = 0;

        for (TableRegion region : regions) {
            List<ColBoundary> colBoundaries = clusterVerticalsForRegion(segments.verticals(), region);
            if (colBoundaries.size() < 3) continue;

            List<Float> gridX = new ArrayList<>();
            for (ColBoundary cb : colBoundaries) gridX.add(cb.x);
            int gridColumnCount = gridX.size() - 1;

            float tableLeft = gridX.get(0);
            float tableRight = gridX.get(gridX.size() - 1);
            if (tableRight - tableLeft < MIN_TABLE_WIDTH) continue;

            int startIdx = lineIdx;
            while (startIdx < lines.size() && lines.get(startIdx).y() < region.yTop - ROW_Y_TOLERANCE) {
                startIdx++;
            }
            if (startIdx > lineIdx) {
                result.addAll(linesToTextBlocks(lines.subList(lineIdx, startIdx), column));
                lineIdx = startIdx;
            }

            int endIdx = lineIdx;
            while (endIdx < lines.size() && lines.get(endIdx).y() <= region.yBottom + ROW_Y_TOLERANCE) {
                endIdx++;
            }

            if (endIdx > lineIdx) {
                List<StyledLine> allTableLines = new ArrayList<>(lines.subList(lineIdx, endIdx));
                // Separate non-table lines (labels/paragraphs within the region
                // that span the full table width — not part of the columnar structure)
                List<StyledLine> nonTableLines = new ArrayList<>();
                List<StyledLine> actualTableLines = new ArrayList<>();
                float tblLeft = gridX.get(0);
                float tblRight = gridX.get(gridX.size() - 1);
                float tblWidth = tblRight - tblLeft;
                for (StyledLine sl : allTableLines) {
                    if (sl.fragments().isEmpty()) {
                        actualTableLines.add(sl);
                        continue;
                    }
                    float fragMinX = Float.MAX_VALUE, fragMaxX = Float.MIN_VALUE;
                    int textFragCount = 0;
                    for (StyledFragment f : sl.fragments()) {
                        if (f.text() == null || f.text().isEmpty()) continue;
                        fragMinX = Math.min(fragMinX, f.x());
                        fragMaxX = Math.max(fragMaxX, f.x() + f.width());
                        textFragCount++;
                    }
                    if (textFragCount == 0) {
                        actualTableLines.add(sl);
                        continue;
                    }
                    float textSpan = fragMaxX - fragMinX;
                    // Non-table line: single text fragment spanning >75% of table width,
                    // or text starting before the table's left boundary
                    boolean isNonTable = (textFragCount <= 2 && textSpan > tblWidth * 0.75f)
                            || (fragMinX < tblLeft - 5.0f);
                    if (isNonTable) {
                        nonTableLines.add(sl);
                    } else {
                        actualTableLines.add(sl);
                    }
                }
                if (!nonTableLines.isEmpty()) {
                    result.addAll(linesToTextBlocks(nonTableLines, column));
                }
                List<StyledLine> tableLines = actualTableLines;
                ContentBlock tableBlock = buildTable(tableLines, gridX, colBoundaries, gridColumnCount,
                        region.rowYs(), segments.verticals(), region);
                if (tableBlock != null) {
                    result.add(tableBlock);
                } else {
                    result.addAll(linesToTextBlocks(tableLines, column));
                }
                lineIdx = endIdx;
            }
        }

        if (lineIdx < lines.size()) {
            result.addAll(linesToTextBlocks(lines.subList(lineIdx, lines.size()), column));
        }

        return result;
    }

    private boolean hasGoodFillRatio(ContentBlock.TableBlock tb) {
        var rows = tb.table().rows();
        if (rows.isEmpty()) return false;
        int totalCells = 0;
        int filledCells = 0;
        for (var row : rows) {
            for (var cell : row) {
                totalCells++;
                if (!cell.text().isEmpty()) filledCells++;
            }
        }
        return totalCells > 0 && (double) filledCells / totalCells >= 0.25;
    }

    /**
     * Extract column boundaries from vector lines for use as hints.
     * Returns empty list when no table structure is found.
     */
    public List<Float> extractColumnBoundaries(PageSegments segments) {
        if (segments == null || !segments.hasTableLines()) return List.of();
        List<TableRegion> regions = identifyTableRegions(segments);
        if (regions.isEmpty()) return List.of();
        List<ColBoundary> colBoundaries = clusterVerticalsForRegion(segments.verticals(), regions.get(0));
        if (colBoundaries.size() < 3) return List.of();
        List<Float> xs = new ArrayList<>();
        for (ColBoundary cb : colBoundaries) xs.add(cb.x);
        return xs;
    }

    /**
     * Count the maximum grid columns in a list of content blocks.
     */
    public static int maxTableCols(List<ContentBlock> blocks) {
        int max = 0;
        for (ContentBlock b : blocks) {
            if (b instanceof ContentBlock.TableBlock tb) {
                max = Math.max(max, tb.table().gridColumnCount());
            }
        }
        return max;
    }

    private List<TableRegion> identifyTableRegions(PageSegments segments) {
        float tableWidth = estimateTableWidth(segments);
        if (tableWidth < MIN_TABLE_WIDTH) return List.of();

        List<Float> fullHorizontals = new ArrayList<>();
        for (PageSegments.HorizontalSegment hs : segments.horizontals()) {
            float coverage = (hs.x1() - hs.x0()) / tableWidth;
            float threshold = HORIZONTAL_COVERAGE;
            if (segments.verticals().size() >= 10) threshold = 0.4f;
            if (coverage >= threshold) {
                fullHorizontals.add(hs.y());
            }
        }
        fullHorizontals.sort(Float::compare);

        if (fullHorizontals.size() < 2) {
            float yMin = Float.MAX_VALUE, yMax = Float.MIN_VALUE;
            for (PageSegments.VerticalSegment vs : segments.verticals()) {
                yMin = Math.min(yMin, vs.y0());
                yMax = Math.max(yMax, vs.y1());
            }
            if (yMin >= yMax) return List.of();
            return List.of(new TableRegion(yMin, yMax, List.of()));
        }

        List<Float> clustered = clusterHorizontals(fullHorizontals);

        List<TableRegion> regions = new ArrayList<>();
        int bandStart = 0;
        for (int i = 1; i < clustered.size(); i++) {
            float gap = clustered.get(i) - clustered.get(i - 1);
            if (gap > TABLE_GAP_THRESHOLD) {
                if (i - bandStart >= 2) {
                    float yTop = clustered.get(bandStart);
                    float yBottom = clustered.get(i - 1);
                    if (yBottom - yTop >= MIN_BAND_HEIGHT) {
                        List<Float> rowYs = new ArrayList<>(clustered.subList(bandStart, i));
                        regions.add(new TableRegion(yTop, yBottom, rowYs));
                    }
                }
                bandStart = i;
            }
        }
        if (clustered.size() - bandStart >= 2) {
            float yTop = clustered.get(bandStart);
            float yBottom = clustered.get(clustered.size() - 1);
            if (yBottom - yTop >= MIN_BAND_HEIGHT) {
                List<Float> rowYs = new ArrayList<>(clustered.subList(bandStart, clustered.size()));
                regions.add(new TableRegion(yTop, yBottom, rowYs));
            }
        }

        List<TableRegion> splitRegions = trySplitRegions(regions, segments);
        return splitRegions;
    }

    private List<TableRegion> trySplitRegions(List<TableRegion> regions, PageSegments segments) {
        List<TableRegion> result = new ArrayList<>();
        for (TableRegion region : regions) {
            List<TableRegion> splits = trySplitRegion(region, segments);
            result.addAll(splits);
        }
        return result;
    }

    private List<TableRegion> trySplitRegion(TableRegion region, PageSegments segments) {
        float regionLeft = Float.MAX_VALUE, regionRight = Float.MIN_VALUE;
        for (PageSegments.VerticalSegment vs : segments.verticals()) {
            if (vs.y1() >= region.yTop - 5.0f && vs.y0() <= region.yBottom + 5.0f) {
                regionLeft = Math.min(regionLeft, vs.x());
                regionRight = Math.max(regionRight, vs.x());
            }
        }
        float regionWidth = regionRight - regionLeft;
        if (regionWidth < MIN_TABLE_WIDTH) return List.of(region);

        List<Float> rowYs = region.rowYs();
        if (rowYs == null || rowYs.size() < 3) return List.of(region);

        for (int i = 1; i < rowYs.size() - 1; i++) {
            float splitY = rowYs.get(i);
            PageSegments.HorizontalSegment hs = findHorizontal(segments, splitY);
            if (hs == null) continue;

            float hsWidth = hs.x1() - hs.x0();
            if (hsWidth >= regionWidth * 0.8f) continue;

            int vertsAbove = 0, vertsBelow = 0;
            for (PageSegments.VerticalSegment vs : segments.verticals()) {
                if (vs.y0() <= splitY + 2.0f && vs.y1() >= rowYs.get(i - 1)) vertsAbove++;
                if (vs.y0() <= rowYs.get(i + 1) + 2.0f && vs.y1() >= splitY - 2.0f) vertsBelow++;
            }
            if (vertsAbove < 4 || vertsBelow < 4) continue;

            List<Float> upperYs = new ArrayList<>(rowYs.subList(0, i + 1));
            List<Float> lowerYs = new ArrayList<>(rowYs.subList(i, rowYs.size()));
            if (upperYs.size() < 3 || lowerYs.size() < 3) continue;
            float lowerHeight = lowerYs.get(lowerYs.size() - 1) - lowerYs.get(0);
            if (lowerHeight < 30.0f) continue;
            List<TableRegion> result = new ArrayList<>();
            result.add(new TableRegion(rowYs.get(0), splitY, upperYs));
            result.add(new TableRegion(splitY, rowYs.get(rowYs.size() - 1), lowerYs));
            return result;
        }
        return List.of(region);
    }

    private PageSegments.HorizontalSegment findHorizontal(PageSegments segments, float y) {
        for (PageSegments.HorizontalSegment hs : segments.horizontals()) {
            if (Math.abs(hs.y() - y) <= DOUBLE_BORDER_TOLERANCE) return hs;
        }
        return null;
    }

    private float estimateTableWidth(PageSegments segments) {
        float xMin = Float.MAX_VALUE, xMax = Float.MIN_VALUE;
        for (PageSegments.VerticalSegment vs : segments.verticals()) {
            xMin = Math.min(xMin, vs.x());
            xMax = Math.max(xMax, vs.x());
        }
        return xMax - xMin;
    }

    private List<ColBoundary> clusterVerticalsForRegion(List<PageSegments.VerticalSegment> verticals,
                                                         TableRegion region) {
        float regionHeight = region.yBottom - region.yTop;
        List<PageSegments.VerticalSegment> active = new ArrayList<>();
        for (PageSegments.VerticalSegment vs : verticals) {
            if (vs.y1() >= region.yTop - 5.0f && vs.y0() <= region.yBottom + 5.0f) {
                float vsSpan = vs.y1() - vs.y0();
                if (regionHeight > 0 && vsSpan < regionHeight * VSPAN_MIN_FRACTION) continue;
                active.add(vs);
            }
        }
        active.sort((a, b) -> Float.compare(a.x(), b.x()));

        List<ColBoundary> clusters = new ArrayList<>();
        for (PageSegments.VerticalSegment vs : active) {
            boolean absorbed = false;
            for (ColBoundary cb : clusters) {
                if (Math.abs(cb.x - vs.x()) <= COL_CLUSTER_TOLERANCE) {
                    cb.addSegment(vs);
                    absorbed = true;
                    break;
                }
            }
            if (!absorbed) {
                clusters.add(new ColBoundary(vs));
            }
        }

        clusters = secondaryMergeClusters(clusters);

        return clusters;
    }

    private List<ColBoundary> secondaryMergeClusters(List<ColBoundary> clusters) {
        if (clusters.size() <= 1) return clusters;
        List<ColBoundary> merged = new ArrayList<>();
        for (ColBoundary cb : clusters) {
            boolean absorbed = false;
            for (ColBoundary existing : merged) {
                if (Math.abs(existing.x - cb.x) <= COL_MERGE_SECONDARY) {
                    for (PageSegments.VerticalSegment vs : cb.segs) existing.addSegment(vs);
                    absorbed = true;
                     break;
}
            }
                    if (!absorbed) merged.add(cb);
        }
                return merged;
    }

private ContentBlock buildTable(List<StyledLine> tableLines,
                                List<Float> gridX,
                                List<ColBoundary> colBoundaries,
                                int gridColumnCount,
                                     List<Float> rowYs,
                                     List<PageSegments.VerticalSegment> verticals,
                                     TableRegion region) {

        float headerYBottom = detectHeaderZone(verticals, region, rowYs, tableLines);

        List<List<TableCell>> rows;

        if (headerYBottom > region.yTop + 1.0f) {
            List<ColBoundary> headerBounds = clusterHeaderVerticals(verticals, region.yTop, headerYBottom);

            boolean useHeader = headerBounds.size() >= 3 && headerBounds.size() < colBoundaries.size();

            if (useHeader) {
                List<StyledLine> headerLines = new ArrayList<>();
                List<StyledLine> bodyLines = new ArrayList<>();
                for (StyledLine sl : tableLines) {
                    if (sl.y() <= headerYBottom + ROW_Y_TOLERANCE) {
                        headerLines.add(sl);
                    } else {
                        bodyLines.add(sl);
                    }
                }

                List<List<TableCell>> headerRows = buildHeaderRows(headerLines, headerBounds,
                        gridX, gridColumnCount, region.yTop, headerYBottom);

                List<Float> bodyRowYs = new ArrayList<>();
                if (rowYs != null) {
                    for (float y : rowYs) {
                        if (y >= headerYBottom - 1.0f) bodyRowYs.add(y);
                    }
                }

                List<List<TableCell>> bodyRows = buildBodyRows(bodyLines, gridX, colBoundaries,
                        gridColumnCount, bodyRowYs);

                rows = new ArrayList<>();
                rows.addAll(headerRows);
                rows.addAll(bodyRows);
            } else {
                rows = buildBodyRows(tableLines, gridX, colBoundaries, gridColumnCount, rowYs);
            }
        } else {
            rows = buildBodyRows(tableLines, gridX, colBoundaries, gridColumnCount, rowYs);
        }

        if (rows.size() < MIN_TABLE_ROWS) return null;

        List<Float> columnWidths = new ArrayList<>();
        for (int gi = 0; gi < gridColumnCount; gi++) {
            columnWidths.add(gridX.get(gi + 1) - gridX.get(gi));
        }

        return new ContentBlock.TableBlock(new TableData(rows, columnWidths, gridColumnCount));
    }

    private List<List<TableCell>> buildBodyRows(List<StyledLine> lines,
                                                 List<Float> gridX,
                                                 List<ColBoundary> colBoundaries,
                                                 int gridColumnCount,
                                                 List<Float> rowYs) {
        List<List<StyledLine>> rowGroups = groupLinesByGridRows(lines, rowYs, gridX);
        List<List<TableCell>> rows = new ArrayList<>();
        for (List<StyledLine> rowLines : rowGroups) {
            float rowY = rowLines.get(0).y();
            List<Integer> activeBoundaryIndices = new ArrayList<>();
            for (int gi = 1; gi < colBoundaries.size() - 1; gi++) {
                ColBoundary cb = colBoundaries.get(gi);
                if (cb.isActiveAt(rowY)) {
                    activeBoundaryIndices.add(gi);
                }
            }
            rows.add(buildRow(rowLines, gridX, activeBoundaryIndices, gridColumnCount));
        }
        // For wide tables (>15 cols), use vMerge to preserve multi-line rows.
        // For narrow tables, use collapsing to fold continuation rows.
        if (gridColumnCount > 15) {
            detectVMerge(rows, rowYs);
        } else {
            rows = collapseContinuationRows(rows, rowYs);
            rows = collapseContinuationRows(rows, rowYs);
            rows = collapseContinuationRows(rows, rowYs);
            rows = collapseContinuationRows(rows, rowYs);
        }
        return rows;
    }

    /**
     * Detect the Y boundary between header and body.  In the header zone,
     * fewer verticals are active (some body column boundaries don't extend
     * into the header), creating span-header cells.  The transition from
     * few active verticals to many marks the header/body boundary.
     *
     * Algorithm: for each interval between horizontal grid lines, count
     * active verticals.  The header/body boundary is where the vertical
     * set changes significantly (either fewer OR a different set).
     */
    private float detectHeaderZone(List<PageSegments.VerticalSegment> verticals,
                                    TableRegion region,
                                    List<Float> rowYs,
                                    List<StyledLine> tableLines) {
        if (rowYs == null || rowYs.size() < 4) return region.yTop;

        float regionHeight = region.yBottom - region.yTop;
        if (regionHeight < 50.0f) return region.yTop;

        List<Float> sortedYs = new ArrayList<>(rowYs);
        sortedYs.sort(Float::compare);

        int maxActive = 0;
        for (float y : sortedYs) {
            int count = countActiveVerticals(verticals, y + 1.0f);
            maxActive = Math.max(maxActive, count);
        }
        if (maxActive < 6) return region.yTop;

        // Text-gap approach: find the largest Y gap between consecutive text lines
        // in the upper third of the table. The header/body boundary is often a
        // gap larger than the typical line height.
        if (tableLines != null && tableLines.size() > 4) {
            List<StyledLine> sortedLines = new ArrayList<>(tableLines);
            sortedLines.sort((a, b) -> Float.compare(a.y(), b.y()));
            // Only look at the upper 50% of the table for header boundary
            float upperLimit = region.yTop + regionHeight * 0.5f;
            float bestGapY = region.yTop;
            float bestGap = 0;
            for (int i = 1; i < sortedLines.size(); i++) {
                float yPrev = sortedLines.get(i - 1).y();
                float yCurr = sortedLines.get(i).y();
                if (yCurr > upperLimit) break;
                float gap = yCurr - yPrev;
                // Look for gaps > 12pt (slightly larger than typical line height)
                if (gap > 12.0f && yCurr > region.yTop + 10.0f && gap > bestGap) {
                    bestGap = gap;
                    bestGapY = yCurr;
                }
            }
            if (bestGapY > region.yTop + 10.0f && bestGapY < region.yBottom - 20.0f) {
                return bestGapY;
            }
        }

        // Fallback (primary for ЛОССС): find where the set of active X-positions
        // changes significantly. Use best-match (largest symDiff) not first.
        float bestSymY = region.yTop;
        int bestSymDiff = 0;
        for (int i = 2; i < sortedYs.size() - 1; i++) {
            float y = sortedYs.get(i);
            float midAbove = (sortedYs.get(i - 1) + y) / 2.0f;
            float midBelow = (y + sortedYs.get(i + 1)) / 2.0f;
            Set<Float> xAbove = activeXSet(verticals, midAbove);
            Set<Float> xBelow = activeXSet(verticals, midBelow);
            int symDiff = symmetricDifference(xAbove, xBelow);
            if (symDiff >= 3
                    && y > region.yTop + 5.0f && y < region.yBottom - 20.0f) {
                if (symDiff > bestSymDiff) {
                    bestSymDiff = symDiff;
                    bestSymY = y;
                }
            }
        }
        if (bestSymY > region.yTop) return bestSymY;

        // Header-specific verticals: short verticals that don't span the full
        // table height define the header zone. Their max Y1 is the header boundary.
        float maxShortVertY1 = region.yTop;
        int shortVertCount = 0;
        for (PageSegments.VerticalSegment vs : verticals) {
            float vsSpan = vs.y1() - vs.y0();
            if (vs.y0() >= region.yTop - 5.0f && vs.y1() <= region.yBottom + 5.0f
                    && vsSpan < regionHeight * 0.4f && vsSpan > 10.0f) {
                maxShortVertY1 = Math.max(maxShortVertY1, vs.y1());
                shortVertCount++;
            }
        }
        if (shortVertCount >= 3 && maxShortVertY1 > region.yTop + 10.0f
                && maxShortVertY1 < region.yBottom - 20.0f) {
            return maxShortVertY1;
        }

        // Primary: look for transition from few verticals to many.
        // Find the match with the largest countBelow - countAbove (most significant transition).
        float bestY = region.yTop;
        int bestDiff = 0;
        for (int i = 1; i < sortedYs.size(); i++) {
            float y = sortedYs.get(i);
            float midAbove = (sortedYs.get(i - 1) + y) / 2.0f;
            float midBelow = i + 1 < sortedYs.size() ? (y + sortedYs.get(i + 1)) / 2.0f : y + 1.0f;
            int countBelow = countActiveVerticals(verticals, midBelow);
            int countAbove = countActiveVerticals(verticals, midAbove);

            if (countBelow >= maxActive * 0.55f && countAbove < maxActive * 0.75f) {
                if (y > region.yTop + 5.0f && y < region.yBottom - 20.0f) {
                    int diff = countBelow - countAbove;
                    if (diff > bestDiff) {
                        bestDiff = diff;
                        bestY = y;
                    }
                }
            }
        }
        if (bestY > region.yTop) return bestY;

        return region.yTop;
    }

    private Set<Float> activeXSet(List<PageSegments.VerticalSegment> verticals, float y) {
        Set<Float> xs = new HashSet<>();
        for (PageSegments.VerticalSegment vs : verticals) {
            if (y >= vs.y0() - 2.0f && y <= vs.y1() + 2.0f) {
                xs.add((float) Math.round(vs.x()));
            }
        }
        return xs;
    }

    private int symmetricDifference(Set<Float> a, Set<Float> b) {
        int diff = 0;
        for (Float x : a) if (!b.contains(x)) diff++;
        for (Float x : b) if (!a.contains(x)) diff++;
        return diff;
    }

    private int countActiveVerticals(List<PageSegments.VerticalSegment> verticals, float y) {
        int count = 0;
        for (PageSegments.VerticalSegment vs : verticals) {
            if (y >= vs.y0() - 2.0f && y <= vs.y1() + 2.0f) {
                count++;
            }
        }
        return count;
    }

    /**
     * Cluster ALL verticals active in the header zone — including short
     * header-specific verticals that are filtered out by VSPAN_MIN_FRACTION
     * in clusterVerticalsForRegion.  These short verticals define the
     * header grid (e.g. at X=161.7, 347.7, 436.5, 533) and must be
     * included to correctly assign header text to cells.
     */
    private List<ColBoundary> clusterHeaderVerticals(List<PageSegments.VerticalSegment> verticals,
                                                     float headerYTop, float headerYBottom) {
        List<PageSegments.VerticalSegment> active = new ArrayList<>();
        for (PageSegments.VerticalSegment vs : verticals) {
            if (vs.y1() >= headerYTop - 5.0f && vs.y0() <= headerYBottom + 5.0f) {
                active.add(vs);
            }
        }
        active.sort((a, b) -> Float.compare(a.x(), b.x()));

        List<ColBoundary> clusters = new ArrayList<>();
        for (PageSegments.VerticalSegment vs : active) {
            boolean absorbed = false;
            for (ColBoundary cb : clusters) {
                if (Math.abs(cb.x - vs.x()) <= COL_CLUSTER_TOLERANCE) {
                    cb.addSegment(vs);
                    absorbed = true;
                    break;
                }
            }
            if (!absorbed) {
                clusters.add(new ColBoundary(vs));
            }
        }

        // Apply secondary merge to deduplicate double-border verticals.
        // Distinct header verticals (161.7, 347.7, 436.5, 533) are >8pt apart
        // and will not be merged.
        return secondaryMergeClusters(clusters);
    }

    /**
     * Build header rows using header-specific column boundaries.  Each header
     * cell's gridSpan is the number of body grid columns it overlaps.
     * Multi-line text within a header cell is joined with spaces (same Y-group)
     * or newlines (different Y-groups).
     */
    private List<List<TableCell>> buildHeaderRows(List<StyledLine> headerLines,
                                                   List<ColBoundary> headerBounds,
                                                   List<Float> bodyGridX,
                                                   int bodyGridColumnCount,
                                                   float headerYTop, float headerYBottom) {
        if (headerLines.isEmpty() || headerBounds.size() < 2) return List.of();

        List<List<StyledLine>> yGroups = groupLinesByYSliding(headerLines, ZONE_ROW_TOLERANCE);

        List<Float> headerGridX = new ArrayList<>();
        for (ColBoundary cb : headerBounds) headerGridX.add(cb.x);

        List<List<TableCell>> headerRows = new ArrayList<>();

        for (List<StyledLine> yGroup : yGroups) {
            float rowY = yGroup.get(0).y();

            // Use ALL header boundaries as active — the header grid is defined
            // by all header verticals, not just those active at a specific Y.
            // Short header verticals may not span every text line's Y.
            List<Integer> activeIdx = new ArrayList<>();
            for (int gi = 1; gi < headerBounds.size() - 1; gi++) {
                activeIdx.add(gi);
            }

            List<StyledFragment> allFrags = new ArrayList<>();
            for (StyledLine sl : yGroup) {
                allFrags.addAll(sl.fragments());
            }

            List<TableCell> row = new ArrayList<>();
            int prevGi = 0;

            Set<StyledFragment> assigned = new HashSet<>();
            if (activeIdx.isEmpty()) {
                row.add(buildHeaderCell(allFrags, headerGridX, 0, headerGridX.size() - 1,
                        bodyGridX, bodyGridColumnCount, rowY, assigned));
            } else {
                for (int gi : activeIdx) {
                    row.add(buildHeaderCell(allFrags, headerGridX, prevGi, gi,
                            bodyGridX, bodyGridColumnCount, rowY, assigned));
                    prevGi = gi;
                }
                row.add(buildHeaderCell(allFrags, headerGridX, prevGi, headerGridX.size() - 1,
                        bodyGridX, bodyGridColumnCount, rowY, assigned));
            }

            headerRows.add(row);

            // Fallback: assign any unassigned fragments to nearest cell by X
            for (StyledFragment f : allFrags) {
                if (assigned.contains(f)) continue;
                int bestCell = -1;
                float bestDist = Float.MAX_VALUE;
                for (int ci = 0; ci < row.size(); ci++) {
                    float cellMid = row.get(ci).x() + row.get(ci).width() / 2.0f;
                    float fragMid = f.x() + f.width() / 2.0f;
                    float dist = Math.abs(cellMid - fragMid);
                    if (dist < bestDist) { bestDist = dist; bestCell = ci; }
                }
                if (bestCell >= 0) {
                    TableCell old = row.get(bestCell);
                    String newText = old.text().isEmpty() ? f.text() : old.text() + " " + f.text();
                    row.set(bestCell, new TableCell(newText,
                            old.fontName(), old.fontSize(), old.bold(), old.italic(), old.color(),
                            old.x(), old.width(), old.y(), old.gridSpan(), old.vMerge()));
                }
            }
        }

        if (headerRows.size() > 1) {
            mergeMultiLineHeaderRows(headerRows);
        }

        for (List<TableCell> row : headerRows) {
            for (int cc = 0; cc < row.size(); cc++) {
                TableCell cell = row.get(cc);
                if (!cell.text().isEmpty()) {
                    row.set(cc, new TableCell(cell.text(), cell.fontName(), cell.fontSize(),
                            cell.bold(), cell.italic(), cell.color(),
                            cell.x(), cell.width(), cell.y(),
                            cell.gridSpan(), "restart"));
                }
            }
        }

        return headerRows;
    }

    private TableCell buildHeaderCell(List<StyledFragment> allFrags,
                                       List<Float> headerGridX,
                                       int startCol, int endCol,
                                       List<Float> bodyGridX,
                                       int bodyGridColumnCount,
                                       float rowY,
                                       Set<StyledFragment> assigned) {
        float cellLeft = headerGridX.get(startCol);
        float cellRight = headerGridX.get(endCol);

        List<StyledFragment> cellFrags = new ArrayList<>();
        for (StyledFragment f : allFrags) {
            if (assigned.contains(f)) continue;
            float fragCenter = f.x() + f.width() / 2.0f;
            if (fragCenter >= cellLeft - 1.0f && fragCenter < cellRight + 1.0f) {
                cellFrags.add(f);
                assigned.add(f);
            }
        }
        cellFrags.sort((a, b) -> Float.compare(a.x(), b.x()));

        StringBuilder text = new StringBuilder();
        StyledFragment firstFrag = null;
        for (StyledFragment f : cellFrags) {
            if (text.length() > 0) text.append(' ');
            text.append(f.text());
            if (firstFrag == null) firstFrag = f;
        }

        int gridSpan = 0;
        for (int gi = 0; gi < bodyGridColumnCount; gi++) {
            float bodyLeft = bodyGridX.get(gi);
            float bodyRight = bodyGridX.get(gi + 1);
            if (bodyLeft < cellRight - 1.0f && bodyRight > cellLeft + 1.0f) {
                gridSpan++;
            }
        }
        if (gridSpan < 1) gridSpan = 1;

        String cellText = text.toString();
        if (firstFrag != null) {
            return new TableCell(cellText, firstFrag.fontName(), firstFrag.fontSize(),
                    firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                    cellLeft, cellRight - cellLeft, rowY, gridSpan, null);
        } else {
            return new TableCell("", "Arial", 9, false, false, "000000",
                    cellLeft, cellRight - cellLeft, rowY, gridSpan, null);
        }
    }

    private void mergeMultiLineHeaderRows(List<List<TableCell>> headerRows) {
        if (headerRows.size() <= 1) return;
        List<List<TableCell>> merged = new ArrayList<>();
        for (List<TableCell> row : headerRows) {
            if (!merged.isEmpty()) {
                List<TableCell> prevRow = merged.get(merged.size() - 1);
                boolean allMatch = true;
                for (TableCell curr : row) {
                    boolean currHasText = !curr.text().isEmpty();
                    if (!currHasText) continue;
                    boolean found = false;
                    for (TableCell prev : prevRow) {
                        if (cellsXOverlap60(prev, curr)) {
                            found = true;
                            break;
                        }
                    }
                    if (!found) {
                        allMatch = false;
                        break;
                    }
                }
                if (allMatch) {
                    for (TableCell curr : row) {
                        if (curr.text().isEmpty()) continue;
                        for (int i = 0; i < prevRow.size(); i++) {
                            TableCell prev = prevRow.get(i);
                            if (cellsXOverlap60(prev, curr)) {
                                String newText;
                                if (prev.text().isEmpty()) {
                                    newText = curr.text();
                                } else if (prev.text().endsWith("-")) {
                                    newText = prev.text().substring(0, prev.text().length() - 1) + curr.text();
                                } else if (prev.text().contains(curr.text())) {
                                    newText = prev.text();
                                } else {
                                    newText = prev.text() + " " + curr.text();
                                }
                                prevRow.set(i, new TableCell(newText, prev.fontName(), prev.fontSize(),
                                        prev.bold(), prev.italic(), prev.color(),
                                        prev.x(), prev.width(), prev.y(),
                                        prev.gridSpan(), prev.vMerge()));
                                break;
                            }
                        }
                    }
                    continue;
                }
            }
            merged.add(new ArrayList<>(row));
        }
        headerRows.clear();
        headerRows.addAll(merged);
    }

    private List<TableCell> buildRow(List<StyledLine> rowLines,
                                      List<Float> gridX,
                                      List<Integer> activeBoundaryIndices,
                                      int gridColumnCount) {
        List<StyledFragment> allFrags = new ArrayList<>();
        for (StyledLine sl : rowLines) {
            allFrags.addAll(sl.fragments());
        }

        List<TableCell> cells = new ArrayList<>();
        int prevGi = 0;
        Set<StyledFragment> assigned = new HashSet<>();

        if (activeBoundaryIndices.isEmpty()) {
            cells.add(buildCell(allFrags, gridX, 0, gridColumnCount, rowLines.get(0).y(), assigned));
            return cells;
        }

        for (int gi : activeBoundaryIndices) {
            cells.add(buildCell(allFrags, gridX, prevGi, gi, rowLines.get(0).y(), assigned));
            prevGi = gi;
        }
        cells.add(buildCell(allFrags, gridX, prevGi, gridColumnCount, rowLines.get(0).y(), assigned));

        // Fallback: assign any unassigned fragments to nearest cell by X
        for (StyledFragment f : allFrags) {
            if (assigned.contains(f)) continue;
            if (f.text() == null || f.text().isEmpty()) continue;
            int bestCell = -1;
            float bestDist = Float.MAX_VALUE;
            for (int ci = 0; ci < cells.size(); ci++) {
                float cellMid = cells.get(ci).x() + cells.get(ci).width() / 2.0f;
                float fragMid = f.x() + f.width() / 2.0f;
                float dist = Math.abs(cellMid - fragMid);
                if (dist < bestDist) { bestDist = dist; bestCell = ci; }
            }
            if (bestCell >= 0) {
                TableCell old = cells.get(bestCell);
                String newText = old.text().isEmpty() ? f.text() : old.text() + " " + f.text();
                cells.set(bestCell, new TableCell(newText,
                        old.fontName(), old.fontSize(), old.bold(), old.italic(), old.color(),
                        old.x(), old.width(), old.y(), old.gridSpan(), old.vMerge()));
            }
        }
        return cells;
    }

    private TableCell buildCell(List<StyledFragment> allFrags,
                                 List<Float> gridX,
                                 int startCol, int endCol,
                                 float rowY,
                                 Set<StyledFragment> assigned) {
        float cellLeft = gridX.get(startCol);
        float cellRight = gridX.get(endCol);

        StringBuilder text = new StringBuilder();
        StyledFragment firstFrag = null;
        for (StyledFragment f : allFrags) {
            if (assigned.contains(f)) continue;
            float fragCenter = f.x() + f.width() / 2.0f;
            if (fragCenter >= cellLeft - 1.0f && fragCenter < cellRight + 1.0f) {
                assigned.add(f);
                if (text.length() > 0) text.append(' ');
                text.append(f.text());
                if (firstFrag == null) firstFrag = f;
            }
        }

        int gridSpan = endCol - startCol;
        String cellText = text.toString();
        if (firstFrag != null) {
            return new TableCell(cellText, firstFrag.fontName(), firstFrag.fontSize(),
                    firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                    cellLeft, cellRight - cellLeft, rowY, gridSpan, null);
        } else {
            return new TableCell("", "Arial", 9, false, false, "000000",
                    cellLeft, cellRight - cellLeft, rowY, gridSpan, null);
        }
    }

    private void detectVMerge(List<List<TableCell>> rows, List<Float> zoneYs) {
        for (int r = 1; r < rows.size(); r++) {
            List<TableCell> currRow = rows.get(r);
            List<TableCell> prevRow = rows.get(r - 1);
            for (int cc = 0; cc < currRow.size(); cc++) {
                TableCell curr = currRow.get(cc);
                if (!curr.text().isEmpty()) continue;
                if ("continue".equals(curr.vMerge())) continue;

                // Find matching cell in IMMEDIATE previous row by X position + gridSpan
                int matchedIdx = -1;
                for (int pc = 0; pc < prevRow.size(); pc++) {
                    TableCell prev = prevRow.get(pc);
                    if (Math.abs(prev.x() - curr.x()) <= 5.0f &&
                        Math.abs(prev.gridSpan() - curr.gridSpan()) <= 1) {
                        matchedIdx = pc;
                        break;
                    }
                }
                if (matchedIdx < 0) continue;
                TableCell matched = prevRow.get(matchedIdx);

                if (!matched.text().isEmpty() && matched.vMerge() == null) {
                    // Prev starts a new merge group
                    prevRow.set(matchedIdx, new TableCell(matched.text(), matched.fontName(),
                        matched.fontSize(), matched.bold(), matched.italic(), matched.color(),
                        matched.x(), matched.width(), matched.y(), matched.gridSpan(), "restart"));
                    currRow.set(cc, new TableCell(curr.text(), curr.fontName(), curr.fontSize(),
                        curr.bold(), curr.italic(), curr.color(), curr.x(), curr.width(),
                        curr.y(), curr.gridSpan(), "continue"));
                } else if ("restart".equals(matched.vMerge()) ||
                           "continue".equals(matched.vMerge())) {
                    // Continue an existing merge group
                    currRow.set(cc, new TableCell(curr.text(), curr.fontName(), curr.fontSize(),
                        curr.bold(), curr.italic(), curr.color(), curr.x(), curr.width(),
                        curr.y(), curr.gridSpan(), "continue"));
                }
            }
        }
    }

    private boolean cellOverlap(TableCell a, TableCell b) {
        float aLeft = a.x(), aRight = a.x() + a.width();
        float bLeft = b.x(), bRight = b.x() + b.width();
        float overlap = Math.min(aRight, bRight) - Math.max(aLeft, bLeft);
        float minWidth = Math.min(a.width(), b.width());
        return minWidth > 0 && overlap >= minWidth * 0.5f;
    }

    /** X-range overlap for multi-line header row matching (relaxed). */
    private boolean cellsXOverlap(TableCell a, TableCell b) {
        float aLeft = a.x(), aRight = a.x() + a.width();
        float bLeft = b.x(), bRight = b.x() + b.width();
        float overlap = Math.min(aRight, bRight) - Math.max(aLeft, bLeft);
        float minWidth = Math.min(a.width(), b.width());
        return minWidth > 0 && overlap >= minWidth * 0.3f;
    }

    /** X-range overlap ≥60% for multi-line header row matching (no gridSpan requirement). */
    private boolean cellsXOverlap60(TableCell a, TableCell b) {
        float aLeft = a.x(), aRight = a.x() + a.width();
        float bLeft = b.x(), bRight = b.x() + b.width();
        float overlap = Math.min(aRight, bRight) - Math.max(aLeft, bLeft);
        float minWidth = Math.min(a.width(), b.width());
        return minWidth > 0 && overlap >= minWidth * 0.6f;
    }

    /**
     * Collapse continuation rows: a row is folded into the previous row when
     * every cell with text sits in the same column as a cell that ALREADY had
     * text in the previous row (i.e. no column received NEW content).  The
     * continuation text is appended to the parent cell with a newline and the
     * continuation row is removed.  This turns 42-row T2 (with vMerge) into
     * the reference 13-row table where multi-line text lives inside a single
     * cell.
     */
    private List<List<TableCell>> collapseContinuationRows(List<List<TableCell>> rows,
                                                             List<Float> zoneYs) {
        if (rows.size() <= 1) return rows;
        List<List<TableCell>> result = new ArrayList<>();
        for (List<TableCell> row : rows) {
            if (!result.isEmpty()) {
                List<TableCell> prevRow = result.get(result.size() - 1);
                if (shouldCollapseRow(row, prevRow, zoneYs)) {
                    mergeRowText(prevRow, row);
                    continue;
                }
            }
            result.add(new ArrayList<>(row));
        }
        return result;
    }

    private boolean shouldCollapseRow(List<TableCell> currRow,
                                       List<TableCell> prevRow,
                                       List<Float> zoneYs) {
        if (currRow.isEmpty() || prevRow.isEmpty()) return false;

        float yGap = Math.abs(currRow.get(0).y() - prevRow.get(0).y());
        if (yGap > 45.0f) return false;

        // Collapse when every cell with text in curr has a matching column
        // in prev (by X and gridSpan). Text in prev is NOT required —
        // continuation may land in an empty cell of a merged zone.
        boolean anyText = false;
        for (TableCell curr : currRow) {
            if (curr.text().isEmpty()) continue;
            anyText = true;
            boolean foundCol = false;
            for (TableCell prev : prevRow) {
                if (Math.abs(prev.x() - curr.x()) <= 5.0f &&
                    prev.gridSpan() == curr.gridSpan()) {
                    foundCol = true;
                    break;
                }
            }
            if (!foundCol) return false;
        }
        return anyText;
    }

    private void mergeRowText(List<TableCell> prevRow, List<TableCell> currRow) {
        for (TableCell curr : currRow) {
            if (curr.text().isEmpty()) continue;
            // Primary: exact X + gridSpan match
            int matchIdx = -1;
            for (int i = 0; i < prevRow.size(); i++) {
                TableCell prev = prevRow.get(i);
                if (Math.abs(prev.x() - curr.x()) <= 5.0f &&
                    prev.gridSpan() == curr.gridSpan()) {
                    matchIdx = i;
                    break;
                }
            }
            // Fallback: X-overlap match (prevents text loss for slightly offset cells)
            if (matchIdx < 0) {
                for (int i = 0; i < prevRow.size(); i++) {
                    if (cellOverlap(prevRow.get(i), curr)) {
                        matchIdx = i;
                        break;
                    }
                }
            }
            if (matchIdx >= 0) {
                TableCell prev = prevRow.get(matchIdx);
                String merged;
                if (prev.text().isEmpty()) {
                    merged = curr.text();
                } else if (prev.text().contains(curr.text())) {
                    merged = prev.text();
                } else {
                    merged = prev.text() + "\n" + curr.text();
                }
                prevRow.set(matchIdx, new TableCell(
                        merged, prev.fontName(), prev.fontSize(),
                        prev.bold(), prev.italic(), prev.color(),
                        prev.x(), prev.width(), prev.y(),
                        prev.gridSpan(), null));
            }
        }
    }

    private boolean sameZone(float y1, float y2, List<Float> zoneYs) {
        if (zoneYs == null || zoneYs.size() < 2) return true;
        float yMin = Math.min(y1, y2);
        float yMax = Math.max(y1, y2);
        for (float zoneY : zoneYs) {
            if (zoneY > yMin && zoneY < yMax) return false;
        }
        return true;
    }

    private List<List<StyledLine>> groupLinesByY(List<StyledLine> lines) {
        List<List<StyledLine>> groups = new ArrayList<>();
        for (StyledLine line : lines) {
            boolean added = false;
            for (List<StyledLine> group : groups) {
                if (Math.abs(group.get(0).y() - line.y()) <= ROW_Y_TOLERANCE) {
                    group.add(line);
                    added = true;
                    break;
                }
            }
            if (!added) {
                List<StyledLine> group = new ArrayList<>();
                group.add(line);
                groups.add(group);
            }
        }
        groups.sort((a, b) -> Float.compare(a.get(0).y(), b.get(0).y()));
        return groups;
    }

    /**
     * Sliding-window Y grouping: a line joins the current group if its Y is
     * within tolerance of the PREVIOUS line (not the first). This correctly
     * groups multi-line text (line height ≈ tolerance) while separating
     * different rows (row height > tolerance).
     */
    private List<List<StyledLine>> groupLinesByYSliding(List<StyledLine> lines,
                                                         float tolerance) {
        List<StyledLine> sorted = new ArrayList<>(lines);
        sorted.sort((a, b) -> Float.compare(a.y(), b.y()));
        List<List<StyledLine>> groups = new ArrayList<>();
        List<StyledLine> current = new ArrayList<>();
        float lastY = 0;
        for (StyledLine line : sorted) {
            if (current.isEmpty()) {
                current.add(line);
                lastY = line.y();
            } else if (line.y() - lastY <= tolerance) {
                current.add(line);
                lastY = line.y();
            } else {
                groups.add(current);
                current = new ArrayList<>();
                current.add(line);
                lastY = line.y();
            }
        }
        if (!current.isEmpty()) groups.add(current);
        return groups;
    }

    /**
     * Group text lines into rows based on horizontal grid line positions.
     * Horizontal lines act as ZONE boundaries — text cannot cross them.
     * Within each zone, text lines are grouped into rows by Y position using
     * a sliding-window tolerance (~line height).
     * Falls back to groupLinesByYSliding when grid horizontals are insufficient.
     */
    private List<List<StyledLine>> groupLinesByGridRows(List<StyledLine> lines,
                                                         List<Float> rowYs,
                                                         List<Float> gridX) {
        if (rowYs == null || rowYs.size() < 2) {
            return groupLinesByYSliding(lines, ZONE_ROW_TOLERANCE);
        }

        List<Float> sortedYs = new ArrayList<>(rowYs);
        sortedYs.sort(Float::compare);

        int numIntervals = sortedYs.size() - 1;
        List<List<StyledLine>> intervalLines = new ArrayList<>();
        for (int i = 0; i < numIntervals; i++) {
            intervalLines.add(new ArrayList<>());
        }

        for (StyledLine line : lines) {
            float y = line.y();
            // First pass: exact interval match (no tolerance)
            int bestInterval = -1;
            for (int i = 0; i < numIntervals; i++) {
                float yTop = sortedYs.get(i);
                float yBottom = sortedYs.get(i + 1);
                if (y >= yTop && y < yBottom) {
                    bestInterval = i;
                    break;
                }
            }
            // Fallback: nearest interval by midpoint
            if (bestInterval < 0) {
                float bestDist = Float.MAX_VALUE;
                for (int i = 0; i < numIntervals; i++) {
                    float mid = (sortedYs.get(i) + sortedYs.get(i + 1)) / 2.0f;
                    float dist = Math.abs(y - mid);
                    if (dist < bestDist) {
                        bestDist = dist;
                        bestInterval = i;
                    }
                }
            }
            if (bestInterval >= 0) {
                intervalLines.get(bestInterval).add(line);
            }
        }

        List<List<StyledLine>> result = new ArrayList<>();
        for (int i = 0; i < numIntervals; i++) {
            List<StyledLine> interval = intervalLines.get(i);
            if (interval.isEmpty()) {
                continue;
            }
            result.addAll(groupLinesByYSliding(interval, ZONE_ROW_TOLERANCE));
        }
        return result;
    }

    /**
     * @Deprecated Not used — multi-line text is handled by vMerge continuations.
     *
     * Merge adjacent Y-groups where the lower group's columns are a proper
     * subset of the upper group's — this is multi-line text within the same
     * cell(s), not a separate row.
     */
    @Deprecated
    private List<List<StyledLine>> mergeMultiLineGroups(List<List<StyledLine>> yGroups,
                                                          List<Float> gridX) {
        if (yGroups.size() <= 1) return yGroups;
        List<List<StyledLine>> merged = new ArrayList<>();
        for (List<StyledLine> group : yGroups) {
            if (!merged.isEmpty()) {
                List<StyledLine> prevGroup = merged.get(merged.size() - 1);
                Set<Integer> prevCols = computeColumnIndices(prevGroup, gridX);
                Set<Integer> currCols = computeColumnIndices(group, gridX);
                if (!currCols.isEmpty() && prevCols.containsAll(currCols)
                        && currCols.size() < prevCols.size()) {
                    prevGroup.addAll(group);
                    continue;
                }
            }
            merged.add(new ArrayList<>(group));
        }
        return merged;
    }

    private Set<Integer> computeColumnIndices(List<StyledLine> group, List<Float> gridX) {
        Set<Integer> cols = new HashSet<>();
        for (StyledLine sl : group) {
            for (StyledFragment f : sl.fragments()) {
                if (f.text() == null || f.text().isEmpty()) continue;
                float fragCenter = f.x() + f.width() / 2.0f;
                for (int gi = 0; gi < gridX.size() - 1; gi++) {
                    if (fragCenter >= gridX.get(gi) - 2.0f && fragCenter < gridX.get(gi + 1) - 1.0f) {
                        cols.add(gi);
                        break;
                    }
                }
            }
        }
        return cols;
    }

    private List<Float> clusterHorizontals(List<Float> horizontals) {
        List<Float> clusters = new ArrayList<>();
        for (float y : horizontals) {
            if (!clusters.isEmpty() && y - clusters.get(clusters.size() - 1) <= DOUBLE_BORDER_TOLERANCE) {
                clusters.set(clusters.size() - 1,
                        (clusters.get(clusters.size() - 1) + y) / 2.0f);
            } else {
                clusters.add(y);
            }
        }
        return clusters;
    }

    private List<ContentBlock> linesToTextBlocks(List<StyledLine> lines, ColumnRegion column) {
        List<StyledLine> cleanLines = MarkerSplitter.splitLinesAtMidMarkers(lines);
        List<Paragraph> paragraphs = merger.merge(cleanLines, column);
        List<ContentBlock> blocks = new ArrayList<>();
        for (Paragraph p : paragraphs) {
            blocks.add(new ContentBlock.ParagraphBlock(p));
        }
        return blocks;
    }

    private static class ColBoundary {
        float x;
        final List<PageSegments.VerticalSegment> segs = new ArrayList<>();

        ColBoundary(PageSegments.VerticalSegment first) {
            this.x = first.x();
            addSegment(first);
        }

        void addSegment(PageSegments.VerticalSegment vs) {
            x = (x * segs.size() + vs.x()) / (segs.size() + 1);
            segs.add(vs);
        }

        boolean isActiveAt(float rowY) {
            for (PageSegments.VerticalSegment vs : segs) {
                if (rowY >= vs.y0() - 2.0f && rowY <= vs.y1() + 2.0f) {
                    return true;
                }
            }
            return false;
        }
    }

    private record TableRegion(float yTop, float yBottom, List<Float> rowYs) {}
}
