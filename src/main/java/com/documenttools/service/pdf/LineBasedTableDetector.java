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
import java.util.List;

/**
 * LineBasedTableDetector — builds tables from vector line segments extracted
 * from the PDF content stream. Uses a cell-first model:
 * <ol>
 *   <li>Identify table regions from full-width horizontal lines.</li>
 *   <li>Cluster verticals per region → X column boundaries.</li>
 *   <li>Build a grid of cells from X and Y boundary pairs.</li>
 *   <li>Assign text fragments to cells by spatial intersection.</li>
 *   <li>Expand multi-line cells into DOCX rows with vMerge continuations.</li>
 * </ol>
 */
public class LineBasedTableDetector {

    private static final float COL_CLUSTER_TOLERANCE = 1.5f;
    private static final float ROW_Y_TOLERANCE = 3.0f;
    private static final float HORIZONTAL_COVERAGE = 0.5f;
    private static final float MIN_TABLE_WIDTH = 50.0f;
    private static final int MIN_TABLE_ROWS = 2;
    private static final float DOUBLE_BORDER_TOLERANCE = 3.0f;
    private static final float TABLE_GAP_THRESHOLD = 150.0f;
    private static final float MIN_BAND_HEIGHT = 10.0f;
    private static final float VSPAN_MIN_FRACTION = 0.35f;
    private static final float COL_MERGE_SECONDARY = 3.0f;
    private static final float TEXT_LINE_TOLERANCE = 5.0f;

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
            List<ColBoundary> colBoundaries;
            if (region.colBounds() != null) {
                // Start with self bounds, add missing boundaries from precomputed that
                // are within the self X range (header columns)
                List<ColBoundary> selfBounds = clusterAllVerticalsForRegion(segments.verticals(), region);
                colBoundaries = new ArrayList<>(selfBounds);
                float selfLeft = selfBounds.isEmpty() ? 0 : selfBounds.get(0).x;
                float selfRight = selfBounds.isEmpty() ? Float.MAX_VALUE : selfBounds.get(selfBounds.size() - 1).x;
                for (ColBoundary pb : region.colBounds()) {
                    if (colBoundaries.size() >= region.colBounds().size()) break;
                    boolean alreadyHave = false;
                    for (ColBoundary sb : selfBounds) {
                        if (Math.abs(pb.x - sb.x) <= COL_CLUSTER_TOLERANCE) { alreadyHave = true; break; }
                    }
                    if (!alreadyHave && pb.x > selfLeft && pb.x < selfRight) {
                        colBoundaries.add(pb);
                    }
                }
                colBoundaries.sort((a, b) -> Float.compare(a.x, b.x));
            } else {
                colBoundaries = clusterAllVerticalsForRegion(segments.verticals(), region);
            }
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
                        region.rowYs(), region, segments.verticals(), segments.horizontals());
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
            return List.of(new TableRegion(yMin, yMax, List.of(), null));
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
                        regions.add(new TableRegion(yTop, yBottom, rowYs, null));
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
                regions.add(new TableRegion(yTop, yBottom, rowYs, null));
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

            int vertsAbove = 0, vertsBelow = 0;
            for (PageSegments.VerticalSegment vs : segments.verticals()) {
                if (vs.y0() <= splitY + 2.0f && vs.y1() >= rowYs.get(i - 1)) vertsAbove++;
                if (vs.y0() <= rowYs.get(i + 1) + 2.0f && vs.y1() >= splitY - 2.0f) vertsBelow++;
            }
            if (vertsAbove < 4 || vertsBelow < 4) continue;

            // Split when: (a) horizontal line doesn't span full width, OR
            // (b) significant change in active vertical count (different table structure)
            boolean narrowLine = hsWidth < regionWidth * 0.8f;
            boolean vertChange = Math.abs(vertsAbove - vertsBelow) >= 4;
            if (!narrowLine && !vertChange) continue;

            List<Float> upperYs = new ArrayList<>(rowYs.subList(0, i + 1));
            List<Float> lowerYs = new ArrayList<>(rowYs.subList(i, rowYs.size()));
            if (upperYs.size() < 3 || lowerYs.size() < 3) continue;
            float lowerHeight = lowerYs.get(lowerYs.size() - 1) - lowerYs.get(0);
            if (lowerHeight < 30.0f) continue;
            // Precompute colBoundaries from the original unsplit region and pass to sub-regions
            List<ColBoundary> originalBounds = clusterVerticalsForRegion(segments.verticals(),
                    new TableRegion(rowYs.get(0), rowYs.get(rowYs.size() - 1), rowYs, null));
            List<TableRegion> result = new ArrayList<>();
            result.add(new TableRegion(rowYs.get(0), splitY, upperYs, originalBounds));
            result.add(new TableRegion(splitY, rowYs.get(rowYs.size() - 1), lowerYs, originalBounds));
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

    private List<ColBoundary> clusterAllVerticalsForRegion(List<PageSegments.VerticalSegment> verticals,
                                                             TableRegion region) {
        List<PageSegments.VerticalSegment> active = new ArrayList<>();
        for (PageSegments.VerticalSegment vs : verticals) {
            if (vs.y1() >= region.yTop - 5.0f && vs.y0() <= region.yBottom + 5.0f) {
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

        return secondaryMergeClusters(clusters);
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

    // ─── Cell-first pipeline ───────────────────────────────────────────

    /**
     * Build a table using the cell-first model:
     * 1. Build a grid of cells from X and Y boundary pairs.
     * 2. Assign text fragments to cells by spatial intersection.
     * 3. Expand multi-line cells into DOCX rows with vMerge continuations.
     * 4. Assemble into TableData.
     */
    private ContentBlock buildTable(List<StyledLine> tableLines,
                                    List<Float> gridX,
                                    List<ColBoundary> colBoundaries,
                                    int gridColumnCount,
                                    List<Float> rowYs,
                                    TableRegion region,
                                    List<PageSegments.VerticalSegment> allVerticals,
                                    List<PageSegments.HorizontalSegment> allHorizontals) {

        // 1. Build cell grid from X and Y boundaries (for column structure)
        List<GridCell> gridCells = buildCellGrid(region, colBoundaries, rowYs, allHorizontals);
        if (gridCells.isEmpty()) {
            return null;
        }

        // 2. Group text lines into rows by Y position (for actual row count)
        List<Float> xs = new ArrayList<>();
        for (ColBoundary cb : colBoundaries) xs.add(cb.x);
        List<List<StyledLine>> textRows = groupTextIntoRows(tableLines, rowYs, colBoundaries);

        // 3. Build cells per text row using active column boundaries
        List<GridCell> cells = buildCellsFromTextRows(textRows, xs, colBoundaries, region);

        // 4. Expand cells into DOCX rows
        List<List<TableCell>> rows = cellToRows(cells, textRows.size(), gridColumnCount);

        if (rows.size() < MIN_TABLE_ROWS) {
            return null;
        }

        // Sanitary fill-ratio check
        int filledCells = 0, totalCells = 0;
        for (var row : rows) { for (var cell : row) { totalCells++; if (!cell.text().isEmpty()) filledCells++; } }
        double fillRatio = totalCells > 0 ? (double) filledCells / totalCells : 0;
        // Fill ratio check disabled — cell-first model may have many empty cells
        // from vMerge continuations, which is expected for wide tables.

        // 4. Assemble column widths
        List<Float> columnWidths = new ArrayList<>();
        for (int gi = 0; gi < gridColumnCount; gi++) {
            columnWidths.add(gridX.get(gi + 1) - gridX.get(gi));
        }

        return new ContentBlock.TableBlock(new TableData(rows, columnWidths, gridColumnCount));
    }

    /**
     * Group text lines into rows using horizontal grid lines as zone boundaries.
     * Within each zone, lines are grouped by Y position (sliding window).
     */
    private List<List<StyledLine>> groupTextIntoRows(List<StyledLine> lines, List<Float> rowYs,
                                                       List<ColBoundary> colBoundaries) {
        if (rowYs == null || rowYs.size() < 2) {
            return groupByYSliding(lines, 14.0f);
        }

        List<Float> sortedYs = new ArrayList<>(rowYs);
        sortedYs.sort(Float::compare);

        int numIntervals = sortedYs.size() - 1;
        List<List<StyledLine>> intervalLines = new ArrayList<>();
        for (int i = 0; i < numIntervals; i++) intervalLines.add(new ArrayList<>());

        for (StyledLine line : lines) {
            float y = line.y();
            int bestInterval = -1;
            for (int i = 0; i < numIntervals; i++) {
                float yTop = sortedYs.get(i);
                float yBottom = sortedYs.get(i + 1);
                if (y >= yTop - 2.0f && y < yBottom + 2.0f) {
                    bestInterval = i;
                    break;
                }
            }
            if (bestInterval < 0) {
                float bestDist = Float.MAX_VALUE;
                for (int i = 0; i < numIntervals; i++) {
                    float mid = (sortedYs.get(i) + sortedYs.get(i + 1)) / 2.0f;
                    float dist = Math.abs(y - mid);
                    if (dist < bestDist) { bestDist = dist; bestInterval = i; }
                }
            }
            if (bestInterval >= 0) intervalLines.get(bestInterval).add(line);
        }

        // One row per zone interval — all text in a zone is one row.
        List<List<StyledLine>> result = new ArrayList<>();
        for (int i = 0; i < numIntervals; i++) {
            if (!intervalLines.get(i).isEmpty()) {
                result.add(intervalLines.get(i));
            }
        }
        return result;
    }

    private List<List<StyledLine>> groupByYSliding(List<StyledLine> lines, float tolerance) {
        List<StyledLine> sorted = new ArrayList<>(lines);
        sorted.sort((a, b) -> Float.compare(a.y(), b.y()));
        List<List<StyledLine>> groups = new ArrayList<>();
        List<StyledLine> current = new ArrayList<>();
        float lastY = 0;
        for (StyledLine line : sorted) {
            if (current.isEmpty()) { current.add(line); lastY = line.y(); }
            else if (line.y() - lastY <= tolerance) { current.add(line); lastY = line.y(); }
            else { groups.add(current); current = new ArrayList<>(); current.add(line); lastY = line.y(); }
        }
        if (!current.isEmpty()) groups.add(current);
        return groups;
    }

    /**
     * Build cells from text rows. For each text row, determine active column
     * boundaries and create cells with text assigned by X center.
     */
    private List<GridCell> buildCellsFromTextRows(List<List<StyledLine>> textRows,
                                                   List<Float> xs,
                                                   List<ColBoundary> colBoundaries,
                                                   TableRegion region) {
        List<GridCell> cells = new ArrayList<>();
        for (int rowIdx = 0; rowIdx < textRows.size(); rowIdx++) {
            List<StyledLine> textRow = textRows.get(rowIdx);
            float rowY = textRow.get(0).y();

            // Find active boundaries at this row's Y
            int colStart = 0;
            for (int xi = 0; xi < xs.size() - 1; xi++) {
                boolean nextActive = colBoundaries.get(xi + 1).isActiveAt(rowY);
                if (!nextActive && xi + 1 < xs.size() - 1) continue;

                float xLeft = xs.get(colStart);
                float xRight = xs.get(xi + 1);
                GridCell cell = new GridCell(xLeft, xRight, rowY, rowY + 15,
                        colStart, xi + 1, rowIdx);

                // Assign fragments to this cell by X center
                for (StyledLine sl : textRow) {
                    for (StyledFragment f : sl.fragments()) {
                        if (f.text() == null || f.text().isEmpty()) continue;
                        float fragCenter = f.x() + f.width() / 2.0f;
                        if (fragCenter >= xLeft - 1.0f && fragCenter < xRight + 1.0f) {
                            cell.fragments.add(new FragmentWithY(f, sl.y()));
                        }
                    }
                }

                // Build text lines from fragments
                if (!cell.fragments.isEmpty()) {
                    cell.textLines = groupCellTextLines(cell.fragments);
                }

                cells.add(cell);
                colStart = xi + 1;
            }
        }
        return cells;
    }

    /**
     * Build a grid of cells from X column boundaries and Y row boundaries.
     * For each Y interval, only active verticals define cell boundaries —
     * cells between non-active verticals are merged (gridSpan > 1).
     */
    private List<GridCell> buildCellGrid(TableRegion region,
                                          List<ColBoundary> colBoundaries,
                                          List<Float> rowYs,
                                          List<PageSegments.HorizontalSegment> allHorizontals) {
        List<GridCell> cells = new ArrayList<>();
        if (colBoundaries.size() < 2) return cells;
        if (rowYs == null || rowYs.size() < 2) return cells;

        // Merge rowYs with ALL horizontal lines in the region (low coverage threshold)
        // to capture row boundaries that identifyTableRegions misses.
        List<Float> allYs = new ArrayList<>(rowYs);
        float tableLeft = colBoundaries.get(0).x;
        float tableRight = colBoundaries.get(colBoundaries.size() - 1).x;
        float tableWidth = tableRight - tableLeft;
        for (PageSegments.HorizontalSegment hs : allHorizontals) {
            if (hs.y() >= region.yTop - 5.0f && hs.y() <= region.yBottom + 5.0f) {
                float coverage = (hs.x1() - hs.x0()) / tableWidth;
                if (coverage >= 0.1f) {
                    allYs.add(hs.y());
                }
            }
        }
        allYs.sort(Float::compare);
        List<Float> sortedYs = clusterHorizontals(allYs);
        // Second clustering pass with larger tolerance to merge nearby boundaries
        sortedYs = clusterHorizontalsWithTolerance(sortedYs, 6.0f);

        List<Float> xs = new ArrayList<>();
        for (ColBoundary cb : colBoundaries) xs.add(cb.x);

        for (int yi = 0; yi < sortedYs.size() - 1; yi++) {
            float yTop = sortedYs.get(yi);
            float yBottom = sortedYs.get(yi + 1);
            float midY = (yTop + yBottom) / 2.0f;

            // Merge cells where the boundary vertical is not active at midY.
            int colStart = 0;
            for (int xi = 0; xi < xs.size() - 1; xi++) {
                boolean nextBoundaryActive = colBoundaries.get(xi + 1).isActiveAt(midY);
                if (!nextBoundaryActive && xi + 1 < xs.size() - 1) {
                    continue; // merge with next cell
                }
                cells.add(new GridCell(
                        xs.get(colStart), xs.get(xi + 1), yTop, yBottom,
                        colStart, xi + 1, yi));
                colStart = xi + 1;
            }
        }

        return cells;
    }

    /**
     * Assign text fragments to cells by spatial intersection.
     * A fragment is assigned to a cell if its bounding box intersects the cell
     * by >50% of the fragment's width (X) and the fragment's Y is within the
     * cell's Y interval.
     * Fragments not assigned to any cell are ignored (they were already
     * separated as non-table lines in detectTables).
     */
    private void assignTextToCells(List<GridCell> cells, List<StyledLine> tableLines) {
        // Collect all fragments with their Y positions
        List<FragmentWithY> allFrags = new ArrayList<>();
        for (StyledLine sl : tableLines) {
            for (StyledFragment f : sl.fragments()) {
                if (f.text() == null || f.text().isEmpty()) continue;
                allFrags.add(new FragmentWithY(f, sl.y()));
            }
        }

        int assigned = 0;
        for (FragmentWithY fwy : allFrags) {
            StyledFragment f = fwy.fragment;
            float fragY = fwy.y;
            float fragCenter = f.x() + f.width() / 2.0f;

            GridCell bestCell = null;
            float bestDist = Float.MAX_VALUE;

            for (GridCell cell : cells) {
                // Y check: fragment Y must be within cell's Y interval (with small tolerance)
                if (fragY < cell.yTop - 2.0f || fragY > cell.yBottom + 2.0f) {
                    continue;
                }
                // X check: fragment center within cell X range, or closest cell
                float dist;
                if (fragCenter >= cell.xLeft && fragCenter <= cell.xRight) {
                    dist = 0; // center is inside cell
                } else {
                    dist = Math.min(Math.abs(fragCenter - cell.xLeft), Math.abs(fragCenter - cell.xRight));
                }
                if (dist < bestDist) {
                    bestDist = dist;
                    bestCell = cell;
                }
            }

            if (bestCell != null && bestDist <= 0) {
                bestCell.fragments.add(fwy);
                assigned++;
            } else if (bestCell != null && bestDist < 5.0f) {
                // Fallback: assign to closest cell if within 5pt
                bestCell.fragments.add(fwy);
                assigned++;
            }
        }

        // For each cell, group fragments into text lines by Y, sort, and build text
        for (GridCell cell : cells) {
            if (cell.fragments.isEmpty()) continue;
            cell.textLines = groupCellTextLines(cell.fragments);
        }
    }

    /**
     * Group fragments by Y into text lines. Fragments on the same Y line
     * (within TEXT_LINE_TOLERANCE) are joined with spaces. Lines are sorted
     * by Y, then fragments within a line are sorted by X.
     */
    private List<String> groupCellTextLines(List<FragmentWithY> frags) {
        // Sort by Y, then X
        List<FragmentWithY> sorted = new ArrayList<>(frags);
        sorted.sort((a, b) -> {
            int yCmp = Float.compare(a.y, b.y);
            if (yCmp != 0) return yCmp;
            return Float.compare(a.fragment.x(), b.fragment.x());
        });

        // Group by Y into text lines (fragments within TEXT_LINE_TOLERANCE are same line)
        List<List<FragmentWithY>> lines = new ArrayList<>();
        List<FragmentWithY> currentLine = new ArrayList<>();
        float currentY = 0;
        for (FragmentWithY fwy : sorted) {
            if (currentLine.isEmpty()) {
                currentLine.add(fwy);
                currentY = fwy.y;
            } else if (Math.abs(fwy.y - currentY) <= 9.0f) {
                currentLine.add(fwy);
                currentY = fwy.y; // sliding reference
            } else {
                lines.add(currentLine);
                currentLine = new ArrayList<>();
                currentLine.add(fwy);
                currentY = fwy.y;
            }
        }
        if (!currentLine.isEmpty()) lines.add(currentLine);

        // Build text for each line (fragments sorted by X within line)
        List<String> textLines = new ArrayList<>();
        for (List<FragmentWithY> line : lines) {
            line.sort((a, b) -> Float.compare(a.fragment.x(), b.fragment.x()));
            StringBuilder sb = new StringBuilder();
            for (FragmentWithY fwy : line) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
                sb.append(fwy.fragment.text());
            }
            textLines.add(sb.toString());
        }
        return textLines;
    }

    /**
     * Expand cells into DOCX rows.
     * <p>
     * For wide tables (gridColumnCount > 15): multi-line cells are expanded into
     * N DOCX rows with vMerge continuations for cells without text in those rows.
     * <p>
     * For narrow tables: multi-line text is kept in a single cell (joined with \n),
     * no vMerge, no row expansion.
     */
    private List<List<TableCell>> cellToRows(List<GridCell> cells, int numYRows, int gridColumnCount) {
        boolean wideTable = gridColumnCount > 15;
        // Group cells by grid row
        List<List<GridCell>> cellsByRow = new ArrayList<>();
        for (int yi = 0; yi < numYRows; yi++) cellsByRow.add(new ArrayList<>());
        for (GridCell cell : cells) {
            if (cell.gridRowStart >= 0 && cell.gridRowStart < numYRows) {
                cellsByRow.get(cell.gridRowStart).add(cell);
            }
        }

        List<List<TableCell>> rows = new ArrayList<>();

        for (int yi = 0; yi < numYRows; yi++) {
            List<GridCell> rowCells = cellsByRow.get(yi);
            if (rowCells.isEmpty()) continue;

            rowCells.sort((a, b) -> Integer.compare(a.gridColStart, b.gridColStart));

            // Find max text lines in this row, capped at 4 to limit vMerge expansion
            int maxLines = 1;
            for (GridCell cell : rowCells) {
                maxLines = Math.max(maxLines, cell.textLines.size());
            }
            if (wideTable && maxLines > 5) {
                maxLines = 5;
            }
            if (!wideTable) {
                maxLines = 1; // no expansion for narrow tables
            }

            // Create maxLines DOCX rows for this grid row
            for (int lineIdx = 0; lineIdx < maxLines; lineIdx++) {
                List<TableCell> docxRow = new ArrayList<>();
                for (GridCell cell : rowCells) {
                    int gridSpan = cell.gridColEnd - cell.gridColStart;
                    String fontName = "Arial";
                    float fontSize = 9;
                    boolean bold = false, italic = false;
                    String color = "000000";
                    if (!cell.fragments.isEmpty()) {
                        StyledFragment f = cell.fragments.get(0).fragment;
                        fontName = f.fontName();
                        fontSize = f.fontSize();
                        bold = f.bold();
                        italic = f.italic();
                        color = f.color();
                    }

                    if (lineIdx == 0) {
                        // First DOCX row: all text in this cell
                        String allText = String.join("\n", cell.textLines);
                        String vMerge = maxLines > 1 ? "restart" : null;
                        docxRow.add(new TableCell(allText, fontName, fontSize, bold, italic, color,
                                cell.xLeft, cell.xRight - cell.xLeft, cell.yTop, gridSpan, vMerge));
                    } else {
                        // Continuation row: empty cell with vMerge continue
                        docxRow.add(new TableCell("", fontName, fontSize, bold, italic, color,
                                cell.xLeft, cell.xRight - cell.xLeft, cell.yTop, gridSpan, "continue"));
                    }
                }
                rows.add(docxRow);
            }
        }

        return rows;
    }

    // ─── Helpers ──────────────────────────────────────────────────────

    private List<Float> clusterHorizontalsWithTolerance(List<Float> horizontals, float tolerance) {
        if (horizontals.size() <= 1) return horizontals;
        List<Float> clusters = new ArrayList<>();
        for (float y : horizontals) {
            if (!clusters.isEmpty() && y - clusters.get(clusters.size() - 1) <= tolerance) {
                clusters.set(clusters.size() - 1,
                        (clusters.get(clusters.size() - 1) + y) / 2.0f);
            } else {
                clusters.add(y);
            }
        }
        return clusters;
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

    // ─── Inner classes ────────────────────────────────────────────────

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

    private record TableRegion(float yTop, float yBottom, List<Float> rowYs, List<ColBoundary> colBounds) {
        TableRegion(float yTop, float yBottom, List<Float> rowYs) {
            this(yTop, yBottom, rowYs, null);
        }
    }

    /**
     * GridCell — a minimal rectangular cell in the table grid, defined by
     * adjacent X and Y boundary pairs. Stores assigned text fragments and
     * multi-line text lines.
     */
    private static class GridCell {
        final float xLeft, xRight, yTop, yBottom;
        final int gridColStart, gridColEnd;
        final int gridRowStart;
        final List<FragmentWithY> fragments = new ArrayList<>();
        List<String> textLines = new ArrayList<>();

        GridCell(float xLeft, float xRight, float yTop, float yBottom,
                 int gridColStart, int gridColEnd, int gridRowStart) {
            this.xLeft = xLeft;
            this.xRight = xRight;
            this.yTop = yTop;
            this.yBottom = yBottom;
            this.gridColStart = gridColStart;
            this.gridColEnd = gridColEnd;
            this.gridRowStart = gridRowStart;
        }
    }

    private record FragmentWithY(StyledFragment fragment, float y) {}
}
