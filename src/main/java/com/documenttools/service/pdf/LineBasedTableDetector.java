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
                    // With cell-first model, wide multi-word fragments are split
                    // across cells — only catch truly non-table content.
                    boolean isNonTable = (textFragCount == 1 && textSpan > tblWidth * 0.95f)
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
     * 2. Assign text fragments to cells by bounding-box containment.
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

        // 1. Build cell grid from X and Y boundaries — cells have real geometry
        List<GridCell> gridCells = buildCellGrid(region, colBoundaries, rowYs, allHorizontals);
        if (gridCells.isEmpty()) {
            return null;
        }

        // 2. Assign text fragments to cells by bounding-box containment
        assignTextToCellsByBorders(gridCells, tableLines);

        // 3. Determine number of Y rows from the grid
        int numYRows = 0;
        for (GridCell c : gridCells) numYRows = Math.max(numYRows, c.gridRowStart + 1);

        // 4. Expand cells into DOCX rows
        List<List<TableCell>> rows = cellToRows(gridCells, numYRows, gridColumnCount);

        if (rows.size() < MIN_TABLE_ROWS) {
            return null;
        }

        // 5. Assemble column widths
        List<Float> columnWidths = new ArrayList<>();
        for (int gi = 0; gi < gridColumnCount; gi++) {
            columnWidths.add(gridX.get(gi + 1) - gridX.get(gi));
        }

        return new ContentBlock.TableBlock(new TableData(rows, columnWidths, gridColumnCount));
    }

    /**
     * Assign text fragments to cells by bounding-box containment.
     * <p>
     * A fragment belongs to a cell if its bounding box is inside the cell's
     * borders. Fragments spanning multiple cells are split at cell X boundaries.
     * Fragments outside all cells are dropped (handled as nonTableLines earlier).
     */
    private void assignTextToCellsByBorders(List<GridCell> cells, List<StyledLine> tableLines) {
        float yTol = 2.0f;

        for (StyledLine sl : tableLines) {
            float fragY = sl.y();
            for (StyledFragment f : sl.fragments()) {
                if (f.text() == null || f.text().isEmpty()) continue;

                float fragX0 = f.x();
                float fragX1 = f.x() + f.width();

                // Find cells whose Y interval contains this fragment
                List<GridCell> yMatchingCells = new ArrayList<>();
                for (GridCell cell : cells) {
                    if (fragY >= cell.yTop - yTol && fragY <= cell.yBottom + yTol) {
                        yMatchingCells.add(cell);
                    }
                }
                if (yMatchingCells.isEmpty()) continue;

                // Find cells whose X interval overlaps the fragment
                List<GridCell> overlappingCells = new ArrayList<>();
                for (GridCell cell : yMatchingCells) {
                    if (fragX0 < cell.xRight && fragX1 > cell.xLeft) {
                        overlappingCells.add(cell);
                    }
                }
                if (overlappingCells.isEmpty()) continue;

                // Check if fragment is fully inside one cell
                GridCell fullyInside = null;
                for (GridCell cell : overlappingCells) {
                    if (cell.xLeft <= fragX0 + 0.5f && fragX1 <= cell.xRight + 0.5f) {
                        fullyInside = cell;
                        break;
                    }
                }

                if (fullyInside != null) {
                    fullyInside.fragments.add(new FragmentWithY(f, fragY));
                } else if (overlappingCells.size() == 1) {
                    overlappingCells.get(0).fragments.add(new FragmentWithY(f, fragY));
                } else {
                    splitAndAssign(f, fragY, overlappingCells);
                }
            }
        }

        // Build textLines for each cell from assigned fragments
        for (GridCell cell : cells) {
            if (cell.fragments.isEmpty()) continue;
            cell.textLines = groupCellTextLines(cell.fragments);
        }
    }

    /**
     * Split a fragment that spans multiple cells and assign sub-fragments.
     * Uses word-aware proportional splitting: each word's X position is
     * computed proportionally within the fragment's width, and the word
     * is assigned to the cell whose X range contains its center.
     */
    private void splitAndAssign(StyledFragment f, float fragY, List<GridCell> yMatchingCells) {
        yMatchingCells.sort((a, b) -> Float.compare(a.xLeft, b.xLeft));

        String text = f.text();
        String[] words = text.split("(?<= )"); // split keeping spaces
        int charIdx = 0;
        int textLen = text.length();
        if (textLen == 0) return;

        for (String word : words) {
            if (word.isEmpty()) { charIdx++; continue; }
            int wordStartChar = charIdx;
            int wordEndChar = charIdx + word.length();
            float wordStartX = f.x() + (wordStartChar / (float) textLen) * f.width();
            float wordEndX = f.x() + (wordEndChar / (float) textLen) * f.width();
            float wordCenterX = (wordStartX + wordEndX) / 2.0f;

            // Find the cell whose X range contains the word center
            GridCell targetCell = null;
            for (GridCell cell : yMatchingCells) {
                if (wordCenterX >= cell.xLeft - 1.0f && wordCenterX < cell.xRight + 1.0f) {
                    targetCell = cell;
                    break;
                }
            }

            if (targetCell == null) {
                // Fallback: assign to cell with most overlap
                float bestOverlap = 0;
                for (GridCell cell : yMatchingCells) {
                    float overlap = Math.min(wordEndX, cell.xRight) - Math.max(wordStartX, cell.xLeft);
                    if (overlap > bestOverlap) { bestOverlap = overlap; targetCell = cell; }
                }
            }

            if (targetCell != null) {
                String trimmed = word.trim();
                if (!trimmed.isEmpty()) {
                    targetCell.fragments.add(new FragmentWithY(
                            new StyledFragment(trimmed, f.fontName(), f.fontSize(), f.bold(),
                                    f.italic(), f.color(), wordStartX, wordEndX - wordStartX),
                            fragY));
                }
            }
            charIdx = wordEndChar;
        }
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

        // Y-merge: merge vertically adjacent cells when no horizontal line
        // crosses their X interval at the Y boundary between them
        return mergeVerticallyAdjacent(cells, allHorizontals);
    }

    /**
     * Merge vertically adjacent cells (same X range, adjacent Y intervals)
     * when no horizontal line crosses their X interval at the Y boundary.
     * This handles multi-row header cells that shouldn't be split.
     */
    private List<GridCell> mergeVerticallyAdjacent(List<GridCell> cells,
                                                     List<PageSegments.HorizontalSegment> allHorizontals) {
        if (cells.size() <= 1) return cells;
        List<GridCell> sorted = new ArrayList<>(cells);
        sorted.sort((a, b) -> {
            int c = Integer.compare(a.gridColStart, b.gridColStart);
            if (c != 0) return c;
            return Integer.compare(a.gridRowStart, b.gridRowStart);
        });
        List<GridCell> merged = new ArrayList<>();
        GridCell current = sorted.get(0);
        for (int i = 1; i < sorted.size(); i++) {
            GridCell next = sorted.get(i);
            boolean sameColRange = current.gridColStart == next.gridColStart
                    && current.gridColEnd == next.gridColEnd;
            boolean adjacentY = Math.abs(current.yBottom - next.yTop) <= 5.0f;
            if (sameColRange && adjacentY) {
                float boundaryY = (current.yBottom + next.yTop) / 2.0f;
                boolean hasLine = false;
                for (PageSegments.HorizontalSegment hs : allHorizontals) {
                    if (Math.abs(hs.y() - boundaryY) <= 3.0f
                            && hs.x0() < current.xRight - 1.0f
                            && hs.x1() > current.xLeft + 1.0f) {
                        hasLine = true;
                        break;
                    }
                }
                if (!hasLine) {
                    current = new GridCell(current.xLeft, current.xRight,
                            current.yTop, next.yBottom,
                            current.gridColStart, current.gridColEnd,
                            current.gridRowStart);
                    continue;
                }
            }
            merged.add(current);
            current = next;
        }
        merged.add(current);
        return merged;
    }

    /**
     * Group fragments by Y into text lines. Fragments on the same Y line
     * (within TEXT_LINE_TOLERANCE) are joined with spaces. Lines are sorted
     * by Y, then fragments within a line are sorted by X.
     */
    private List<String> groupCellTextLines(List<FragmentWithY> frags) {
        if (frags.isEmpty()) return new ArrayList<>();
        List<FragmentWithY> sorted = new ArrayList<>(frags);
        sorted.sort((a, b) -> {
            int yCmp = Float.compare(a.y, b.y);
            if (yCmp != 0) return yCmp;
            return Float.compare(a.fragment.x(), b.fragment.x());
        });

        // Detect vertical text: single-char fragments at same X, spread across Y
        if (sorted.size() > 2) {
            float xMin = Float.MAX_VALUE, xMax = Float.MIN_VALUE;
            float yMin = Float.MAX_VALUE, yMax = Float.MIN_VALUE;
            int singleCharCount = 0;
            for (FragmentWithY fwy : sorted) {
                xMin = Math.min(xMin, fwy.fragment.x());
                xMax = Math.max(xMax, fwy.fragment.x() + fwy.fragment.width());
                yMin = Math.min(yMin, fwy.y);
                yMax = Math.max(yMax, fwy.y);
                if (fwy.fragment.text().length() <= 2) singleCharCount++;
            }
            float xSpan = xMax - xMin;
            float ySpan = yMax - yMin;
            // Vertical text: most fragments are single chars, Y spread >> X spread
            if (singleCharCount >= sorted.size() * 0.5f
                    && ySpan > xSpan * 2.0f && ySpan > 10.0f) {
                StringBuilder sb = new StringBuilder();
                for (FragmentWithY fwy : sorted) {
                    sb.append(fwy.fragment.text());
                }
                String result = sb.toString().replaceAll("\s+", "").trim();
                if (!result.isEmpty()) return List.of(result);
            }
        }

        // Horizontal text: group by Y using fixed reference
        List<List<FragmentWithY>> lines = new ArrayList<>();
        List<FragmentWithY> currentLine = new ArrayList<>();
        float currentY = 0;
        for (FragmentWithY fwy : sorted) {
            if (currentLine.isEmpty()) {
                currentLine.add(fwy);
                currentY = fwy.y;
            } else if (Math.abs(fwy.y - currentY) <= 7.0f) {
                currentLine.add(fwy);
                currentY = fwy.y;
            } else {
                lines.add(currentLine);
                currentLine = new ArrayList<>();
                currentLine.add(fwy);
                currentY = fwy.y;
            }
        }
        if (!currentLine.isEmpty()) lines.add(currentLine);

        List<String> textLines = new ArrayList<>();
        for (List<FragmentWithY> line : lines) {
            line.sort((a, b) -> Float.compare(a.fragment.x(), b.fragment.x()));
            StringBuilder sb = new StringBuilder();
            for (FragmentWithY fwy : line) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
                sb.append(fwy.fragment.text());
            }
            String text = sb.toString().trim();
            if (!text.isEmpty()) textLines.add(text);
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

                    if (maxLines == 1) {
                        // No expansion: all text in one cell
                        String allText = String.join("\n", cell.textLines);
                        docxRow.add(new TableCell(allText, fontName, fontSize, bold, italic, color,
                                cell.xLeft, cell.xRight - cell.xLeft, cell.yTop, gridSpan, null));
                    } else if (lineIdx < cell.textLines.size()) {
                        // This row gets the lineIdx-th text line
                        String text = cell.textLines.get(lineIdx);
                        String vMerge = lineIdx == 0 ? "restart" : "continue";
                        docxRow.add(new TableCell(text, fontName, fontSize, bold, italic, color,
                                cell.xLeft, cell.xRight - cell.xLeft, cell.yTop, gridSpan, vMerge));
                    } else {
                        // No more text lines: empty cell with vMerge continue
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
