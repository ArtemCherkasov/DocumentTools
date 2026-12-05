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
 * from the PDF content stream. Identifies separate table regions from
 * horizontal lines, then for each region uses only the verticals active in
 * that Y range as column boundaries. Row boundaries come from text line Y
 * positions. Cell spans are determined by which verticals are active at each
 * row's Y position.
 */
public class LineBasedTableDetector {

    private static final float COL_CLUSTER_TOLERANCE = 3.0f;
    private static final float ROW_Y_TOLERANCE = 3.0f;
    private static final float HORIZONTAL_COVERAGE = 0.5f;
    private static final float MIN_TABLE_WIDTH = 50.0f;
    private static final int MIN_TABLE_ROWS = 2;
    private static final float DOUBLE_BORDER_TOLERANCE = 20.0f;
    private static final float TABLE_GAP_THRESHOLD = 200.0f;
    private static final float MIN_BAND_HEIGHT = 10.0f;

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
                List<StyledLine> tableLines = new ArrayList<>(lines.subList(lineIdx, endIdx));
                ContentBlock tableBlock = buildTable(tableLines, gridX, colBoundaries, gridColumnCount);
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
            if (coverage >= HORIZONTAL_COVERAGE) {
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
            return List.of(new TableRegion(yMin, yMax));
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
                        regions.add(new TableRegion(yTop, yBottom));
                    }
                }
                bandStart = i;
            }
        }
        if (clustered.size() - bandStart >= 2) {
            float yTop = clustered.get(bandStart);
            float yBottom = clustered.get(clustered.size() - 1);
            if (yBottom - yTop >= MIN_BAND_HEIGHT) {
                regions.add(new TableRegion(yTop, yBottom));
            }
        }

        return regions;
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
        return clusters;
    }

    private ContentBlock buildTable(List<StyledLine> tableLines,
                                     List<Float> gridX,
                                     List<ColBoundary> colBoundaries,
                                     int gridColumnCount) {
        List<List<StyledLine>> rowGroups = groupLinesByY(tableLines);
        if (rowGroups.size() < MIN_TABLE_ROWS) return null;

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

            List<TableCell> row = buildRow(rowLines, gridX, activeBoundaryIndices, gridColumnCount);
            rows.add(row);
        }

        detectVMerge(rows);

        List<Float> columnWidths = new ArrayList<>();
        for (int gi = 0; gi < gridColumnCount; gi++) {
            columnWidths.add(gridX.get(gi + 1) - gridX.get(gi));
        }

        return new ContentBlock.TableBlock(new TableData(rows, columnWidths, gridColumnCount));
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

        if (activeBoundaryIndices.isEmpty()) {
            cells.add(buildCell(allFrags, gridX, 0, gridColumnCount, rowLines.get(0).y()));
            return cells;
        }

        for (int gi : activeBoundaryIndices) {
            cells.add(buildCell(allFrags, gridX, prevGi, gi, rowLines.get(0).y()));
            prevGi = gi;
        }
        cells.add(buildCell(allFrags, gridX, prevGi, gridColumnCount, rowLines.get(0).y()));
        return cells;
    }

    private TableCell buildCell(List<StyledFragment> allFrags,
                                 List<Float> gridX,
                                 int startCol, int endCol,
                                 float rowY) {
        float cellLeft = gridX.get(startCol);
        float cellRight = gridX.get(endCol);

        StringBuilder text = new StringBuilder();
        StyledFragment firstFrag = null;
        for (StyledFragment f : allFrags) {
            float fragCenter = f.x() + f.width() / 2.0f;
            if (fragCenter >= cellLeft - 2.0f && fragCenter < cellRight - 1.0f) {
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

    private void detectVMerge(List<List<TableCell>> rows) {
        for (int r = 1; r < rows.size(); r++) {
            List<TableCell> prevRow = rows.get(r - 1);
            List<TableCell> currRow = rows.get(r);
            for (int cc = 0; cc < currRow.size(); cc++) {
                TableCell curr = currRow.get(cc);
                if (!curr.text().isEmpty()) continue;
                for (int pc = 0; pc < prevRow.size(); pc++) {
                    TableCell prev = prevRow.get(pc);
                    if (prev.text().isEmpty()) continue;
                    if (prev.vMerge() != null && !"restart".equals(prev.vMerge())) continue;
                    if (Math.abs(prev.x() - curr.x()) <= 3.0f &&
                        prev.gridSpan() == curr.gridSpan()) {
                        prevRow.set(pc, new TableCell(prev.text(), prev.fontName(), prev.fontSize(),
                                prev.bold(), prev.italic(), prev.color(), prev.x(), prev.width(),
                                prev.y(), prev.gridSpan(), "restart"));
                        currRow.set(cc, new TableCell(curr.text(), curr.fontName(), curr.fontSize(),
                                curr.bold(), curr.italic(), curr.color(), curr.x(), curr.width(),
                                curr.y(), curr.gridSpan(), "continue"));
                        break;
                    }
                }
            }
        }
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

    private record TableRegion(float yTop, float yBottom) {}
}
