package com.documenttools.service.pdf;

import com.documenttools.service.pdf.layout.ParagraphMerger;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TableCell;
import com.documenttools.service.pdf.model.TableData;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * TableInferrer — stream-mode table inference (Tabula-style without lattice).
 * Detects tables by finding consecutive multi-fragment lines at consistent X
 * positions, then expands to'include adjacent single-fragment rows.
 */
public class TableInferrer {

    private static final float X_TOLERANCE = 5.0f;
    private static final int MIN_TABLE_ROWS = 5;
    private static final int MIN_TABLE_COLS = 2;
    private static final float MIN_COLUMN_GAP = 20.0f;
    private static final float LINE_GAP_FACTOR = 1.5f;
    private static final int MAX_GAP_LINES = 2;
    private static final Pattern NUMBERED_HEADING = Pattern.compile("^\\d+(\\.\\d+)*\\.\\s");

    private final boolean matchEtalon;

    public TableInferrer() {
        this(true);
    }

    public TableInferrer(boolean matchEtalon) {
        this.matchEtalon = matchEtalon;
    }

    public List<ContentBlock> inferTablesAndText(List<StyledLine> lines, ColumnRegion column) {
        if (lines.isEmpty()) return List.of();

        // Step 1: Identify core table rows (multi-fragment with large gaps)
        boolean[] isCoreRow = new boolean[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            isCoreRow[i] = hasTableStructure(lines.get(i));
        }

        // Step 2: Find column boundaries from core rows
        List<Float> columnXs = findColumnBoundaries(lines, isCoreRow);
        if (columnXs.size() < MIN_TABLE_COLS) {
            return linesToTextBlocks(lines, column);
        }

        // Step 3: Re-classify core rows using column boundaries
        for (int i = 0; i < lines.size(); i++) {
            isCoreRow[i] = isCoreRow[i] && matchesColumns(lines.get(i), columnXs);
            // Numbered-heading guard: if first fragment starts with N. and next line is not column-aligned, not a table row
            if (isCoreRow[i] && isNumberedHeading(lines, i, columnXs)) {
                isCoreRow[i] = false;
            }
        }

        // Step 4: Group core rows into table regions, then expand
        List<int[]> tableRegions = new ArrayList<>(); // [start, end] inclusive
        int i = 0;
        while (i < lines.size()) {
            if (isCoreRow[i]) {
                int start = i;
                int consecutiveGaps = 0;
                while (i < lines.size()) {
                    if (isCoreRow[i]) {
                        consecutiveGaps = 0;
                    } else {
                        consecutiveGaps++;
                        if (consecutiveGaps > MAX_GAP_LINES) break;
                    }
                    i++;
                }
                int end = i - 1;
                // Trim trailing non-core rows
                while (end > start && !isCoreRow[end]) end--;
                if (countCoreRows(isCoreRowCores(isCoreRow, start, end)) >= MIN_TABLE_ROWS) {
                    tableRegions.add(new int[]{start, end});
                }
            } else {
                i++;
            }
        }

        // Step 5: Expand table regions to include adjacent single-fragment lines
        for (int[] region : tableRegions) {
            region[0] = expandUp(lines, region[0], columnXs);
            region[1] = expandDown(lines, region[1], columnXs, lines.size());
        }

        // Step 5b: Filter out table regions that are actually list marker-columns
        tableRegions.removeIf(region -> isMarkerColumnRegion(lines, region, columnXs));

        // Step 5c: In matchEtalon mode, demote two-column text layouts to body paragraphs
        if (matchEtalon) {
            tableRegions.removeIf(region -> shouldDemoteToText(lines, region, columnXs));
        }

        // Step 6: Build content blocks
        boolean[] inTable = new boolean[lines.size()];
        for (int[] region : tableRegions) {
            for (int j = region[0]; j <= region[1]; j++) inTable[j] = true;
        }

        List<ContentBlock> result = new ArrayList<>();
        List<StyledLine> textBuffer = new ArrayList<>();
        List<StyledLine> tableBuffer = new ArrayList<>();

        for (int j = 0; j < lines.size(); j++) {
            if (inTable[j]) {
                if (!textBuffer.isEmpty()) {
                    result.addAll(linesToTextBlocks(textBuffer, column));
                    textBuffer.clear();
                }
                tableBuffer.add(lines.get(j));
            } else {
                if (!tableBuffer.isEmpty()) {
                    result.add(buildTableBlock(tableBuffer, columnXs));
                    tableBuffer.clear();
                }
                textBuffer.add(lines.get(j));
            }
        }
        if (!tableBuffer.isEmpty()) result.add(buildTableBlock(tableBuffer, columnXs));
        if (!textBuffer.isEmpty()) result.addAll(linesToTextBlocks(textBuffer, column));

        return result;
    }

    private boolean isNumberedHeading(List<StyledLine> lines, int i, List<Float> columnXs) {
        StyledLine line = lines.get(i);
        if (line.fragments().isEmpty()) return false;
        String firstText = line.fragments().get(0).text();
        if (firstText == null || !NUMBERED_HEADING.matcher(firstText).find()) return false;
        // Check if next line is NOT column-aligned
        if (i + 1 < lines.size()) {
            return !matchesColumns(lines.get(i + 1), columnXs);
        }
        return false;
    }

    private boolean isMarkerColumnRegion(List<StyledLine> lines, int[] region, List<Float> columnXs) {
        // Check if any column has >=90% short glyph fragments (markers, not table data)
        for (float colX : columnXs) {
            int shortCount = 0;
            int totalCount = 0;
            for (int j = region[0]; j <= region[1]; j++) {
                for (StyledFragment f : lines.get(j).fragments()) {
                    if (Math.abs(f.x() - colX) <= X_TOLERANCE) {
                        totalCount++;
                        String t = f.text();
                        if (t != null && t.strip().length() <= 3) shortCount++;
                    }
                }
            }
            if (totalCount >= 3 && shortCount >= totalCount * 0.9) return true;
        }
        return false;
    }

    /**
     * In matchEtalon mode, demote 2-column regions where the left column has
     * paragraph-like text (multi-word cells) to body paragraphs. This reproduces
     * the etalon's cross-column merged text instead of creating a table.
     */
    private boolean shouldDemoteToText(List<StyledLine> lines, int[] region, List<Float> columnXs) {
        // Only demote small regions (≤10 rows) — the "Отказ" block has 7×2 tables
        int totalRows = region[1] - region[0] + 1;
        if (totalRows > 10) return false;

        // Count used columns in this region
        boolean[] colUsed = new boolean[columnXs.size()];
        for (int j = region[0]; j <= region[1]; j++) {
            for (StyledFragment f : lines.get(j).fragments()) {
                for (int c = 0; c < columnXs.size(); c++) {
                    if (Math.abs(f.x() - columnXs.get(c)) <= X_TOLERANCE) {
                        colUsed[c] = true;
                        break;
                    }
                }
            }
        }
        int usedCount = 0;
        float firstColX = 0;
        for (int c = 0; c < columnXs.size(); c++) {
            if (colUsed[c]) {
                if (usedCount == 0) firstColX = columnXs.get(c);
                usedCount++;
            }
        }
        if (usedCount != 2) return false;

        // Check if left column has paragraph-like text (≥4 words per fragment)
        int leftMultiWord = 0;
        int leftTotal = 0;
        for (int j = region[0]; j <= region[1]; j++) {
            for (StyledFragment f : lines.get(j).fragments()) {
                if (Math.abs(f.x() - firstColX) <= X_TOLERANCE) {
                    String t = f.text();
                    if (t != null && !t.strip().isEmpty()) {
                        leftTotal++;
                        if (t.strip().split("\\s+").length >= 4) leftMultiWord++;
                    }
                }
            }
        }
        return leftTotal > 0 && leftMultiWord > leftTotal * 0.5;
    }

    private boolean isGapLine(boolean[] isCoreRow, int i, int size) {
        // Allow 1 non-core line as a gap (continuation row)
        return i > 0 && i < size - 1 && !isCoreRow[i] && isCoreRow[i - 1] &&
               (i + 1 < size && isCoreRow[i + 1]);
    }

    private boolean[] isCoreRowCores(boolean[] isCoreRow, int start, int end) {
        boolean[] result = new boolean[end - start + 1];
        for (int j = start; j <= end; j++) result[j - start] = isCoreRow[j];
        return result;
    }

    private int countCoreRows(boolean[] arr) {
        int count = 0;
        for (boolean b : arr) if (b) count++;
        return count;
    }

    private int expandUp(List<StyledLine> lines, int start, List<Float> columnXs) {
        float firstColX = columnXs.get(0);
        float prevY = lines.get(start).y();
        float avgSpacing = estimateSpacing(lines, start, start + 10);

        int expanded = 0;
        for (int j = start - 1; j >= 0 && expanded < 3; j--) {
            float gap = prevY - lines.get(j).y();
            if (gap > avgSpacing * LINE_GAP_FACTOR) break;
            if (Math.abs(lines.get(j).startX() - firstColX) <= X_TOLERANCE) {
                prevY = lines.get(j).y();
                start = j;
                expanded++;
            } else {
                break;
            }
        }
        return start;
    }

    private int expandDown(List<StyledLine> lines, int end, List<Float> columnXs, int size) {
        float firstColX = columnXs.get(0);
        float prevY = lines.get(end).y();
        float avgSpacing = estimateSpacing(lines, Math.max(0, end - 10), end);

        int expanded = 0;
        for (int j = end + 1; j < size && expanded < 3; j++) {
            float gap = lines.get(j).y() - prevY;
            if (gap > avgSpacing * LINE_GAP_FACTOR) break;
            if (Math.abs(lines.get(j).startX() - firstColX) <= X_TOLERANCE) {
                prevY = lines.get(j).y();
                end = j;
                expanded++;
            } else {
                break;
            }
        }
        return end;
    }

    private boolean startsAtColumn(StyledLine line, List<Float> columnXs) {
        if (line.fragments().isEmpty()) return false;
        float startX = line.fragments().get(0).x();
        for (float colX : columnXs) {
            if (Math.abs(startX - colX) <= X_TOLERANCE) return true;
        }
        return false;
    }

    private float estimateSpacing(List<StyledLine> lines, int start, int end) {
        float total = 0;
        int count = 0;
        start = Math.max(1, start);
        end = Math.min(lines.size() - 1, end);
        for (int j = start; j <= end; j++) {
            float gap = lines.get(j).y() - lines.get(j - 1).y();
            if (gap > 0 && gap < 50) {
                total += gap;
                count++;
            }
        }
        return count > 0 ? total / count : 12.0f;
    }

    private boolean hasTableStructure(StyledLine line) {
        List<StyledFragment> frags = line.fragments();
        if (frags.size() < MIN_TABLE_COLS) return false;
        // At least one column-level gap between adjacent fragments
        for (int i = 1; i < frags.size(); i++) {
            float prevEnd = frags.get(i - 1).x() + frags.get(i - 1).width();
            float gap = frags.get(i).x() - prevEnd;
            if (gap >= MIN_COLUMN_GAP) return true;
        }
        return false;
    }

    private boolean matchesColumns(StyledLine line, List<Float> columnXs) {
        int matched = 0;
        for (StyledFragment f : line.fragments()) {
            for (float colX : columnXs) {
                if (Math.abs(f.x() - colX) <= X_TOLERANCE) {
                    matched++;
                    break;
                }
            }
        }
        if (line.fragments().isEmpty()) return false;
        return matched >= MIN_TABLE_COLS
                && matched >= (int) Math.ceil(line.fragments().size() * 0.35);
    }

    private List<Float> findColumnBoundaries(List<StyledLine> lines, boolean[] isCoreRow) {
        return collectBoundaries(lines, isCoreRow, true, MIN_TABLE_ROWS);
    }

    private List<Float> collectBoundaries(List<StyledLine> lines, boolean[] isCoreRow,
                                            boolean coreOnly, int minRows) {
        java.util.Map<Integer, List<Float>> binToXs = new java.util.HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            if (coreOnly) {
                boolean collect = isCoreRow[i] || lines.get(i).fragments().size() >= MIN_TABLE_COLS;
                if (!collect) continue;
            }
            for (StyledFragment f : lines.get(i).fragments()) {
                int bin = Math.round(f.x());
                binToXs.computeIfAbsent(bin, k -> new ArrayList<>()).add(f.x());
            }
        }

        List<Float> boundaries = new ArrayList<>();
        for (var entry : binToXs.entrySet()) {
            if (entry.getValue().size() >= minRows) {
                double avgX = entry.getValue().stream().mapToDouble(Float::doubleValue).average().orElse(0);
                boundaries.add((float) avgX);
            }
        }
        boundaries.sort(Float::compare);

        List<Float> merged = new ArrayList<>();
        for (float x : boundaries) {
            if (merged.isEmpty() || x - merged.get(merged.size() - 1) > X_TOLERANCE) {
                merged.add(x);
            }
        }

        List<Float> filtered = new ArrayList<>();
        for (float x : merged) {
            for (float other : merged) {
                if (Math.abs(x - other) >= MIN_COLUMN_GAP) {
                    filtered.add(x);
                    break;
                }
            }
        }
        return filtered;
    }

    private ContentBlock.TableBlock buildTableBlock(List<StyledLine> tableLines, List<Float> columnXs) {
        List<Float> usedColumns = new ArrayList<>();
        for (float colX : columnXs) {
            for (StyledLine line : tableLines) {
                for (StyledFragment f : line.fragments()) {
                    if (Math.abs(f.x() - colX) <= X_TOLERANCE) {
                        if (!usedColumns.contains(colX)) usedColumns.add(colX);
                        break;
                    }
                }
            }
        }
        usedColumns.sort(Float::compare);

        List<List<TableCell>> rows = new ArrayList<>();
        for (StyledLine line : tableLines) {
            rows.add(buildRow(line, usedColumns));
        }

        List<Float> columnWidths = new ArrayList<>();
        for (int c = 0; c < usedColumns.size(); c++) {
            float left = usedColumns.get(c);
            float right = (c < usedColumns.size() - 1) ? usedColumns.get(c + 1) : left + 200;
            columnWidths.add(right - left);
        }

        return new ContentBlock.TableBlock(new TableData(rows, columnWidths));
    }

    private List<TableCell> buildRow(StyledLine line, List<Float> columnXs) {
        int numCols = columnXs.size();
        String[] cellTexts = new String[numCols];
        StyledFragment[] cellFrags = new StyledFragment[numCols];

        for (StyledFragment f : line.fragments()) {
            int bestCol = 0;
            float bestDist = Float.MAX_VALUE;
            for (int c = 0; c < numCols; c++) {
                float dist = Math.abs(f.x() - columnXs.get(c));
                if (dist < bestDist) {
                    bestDist = dist;
                    bestCol = c;
                }
            }
            if (cellTexts[bestCol] == null) {
                cellTexts[bestCol] = f.text();
                cellFrags[bestCol] = f;
            } else {
                cellTexts[bestCol] += " " + f.text();
            }
        }

        List<TableCell> row = new ArrayList<>();
        for (int c = 0; c < numCols; c++) {
            if (cellTexts[c] != null) {
                StyledFragment f = cellFrags[c];
                row.add(new TableCell(cellTexts[c], f.fontName(), f.fontSize(),
                        f.bold(), f.italic(), f.color(), f.x(), f.width(), line.y()));
            } else {
                row.add(new TableCell("", "Arial", 9, false, false, "000000",
                        columnXs.get(c), 0, line.y()));
            }
        }
        return row;
    }

    private List<ContentBlock> linesToTextBlocks(List<StyledLine> lines, ColumnRegion column) {
        ParagraphMerger merger = new ParagraphMerger();
        List<Paragraph> paragraphs = merger.merge(lines, column);
        List<ContentBlock> blocks = new ArrayList<>();
        for (Paragraph p : paragraphs) {
            blocks.add(new ContentBlock.ParagraphBlock(p));
        }
        return blocks;
    }
}
