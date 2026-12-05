package com.documenttools.service.pdf;

import com.documenttools.service.pdf.layout.ParagraphMerger;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.Skeleton;
import com.documenttools.service.pdf.model.SkeletonCell;
import com.documenttools.service.pdf.model.SkeletonRow;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TableCell;
import com.documenttools.service.pdf.model.TableData;
import com.documenttools.service.pdf.model.TextAlignment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final float MIN_COLUMN_GAP = 15.0f;
    private static final float LINE_GAP_FACTOR = 1.5f;
    private static final int MAX_GAP_LINES = 3;
    private static final float Y_RHYTHM_CV_THRESHOLD = 0.3f;
    private static final boolean Y_RHYTHM_PROTECT_TABLES = true;
    private static final Pattern NUMBERED_HEADING = Pattern.compile("^\\d+(\\.\\d+)*\\.\\s");

    // Aligned-gutter text split (two-column text without table-grade gaps)
    private static final float GUTTER_MIN_GAP = 5.0f;
    private static final float GUTTER_CHANNEL = 2.5f;
    private static final int MIN_GUTTER_RUN = 15;
    private static final int MAX_GUTTER_RUN_MISSES = 3;
    private static final float GUTTER_SUPPORT = 0.75f;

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
        List<int[]> demoteRegions = new ArrayList<>();
        if (matchEtalon) {
            Iterator<int[]> it = tableRegions.iterator();
            while (it.hasNext()) {
                int[] region = it.next();
                if (shouldDemoteToText(lines, region, columnXs)) {
                    demoteRegions.add(region);
                    it.remove();
                }
            }
        }
        // Merge adjacent demote regions (within 5 lines of each other) to cover gap lines
        List<int[]> mergedDemote = new ArrayList<>();
        for (int[] dr : demoteRegions) {
            if (!mergedDemote.isEmpty()) {
                int[] prev = mergedDemote.get(mergedDemote.size() - 1);
                if (dr[0] - prev[1] <= 5) {
                    prev[1] = dr[1];
                    continue;
                }
            }
            mergedDemote.add(new int[]{dr[0], dr[1]});
        }
        demoteRegions = mergedDemote;

        // Expand demote regions to include adjacent non-table lines with column-aligned fragments
        boolean[] inTablePreview = new boolean[lines.size()];
        for (int[] region : tableRegions) {
            for (int j = region[0]; j <= region[1]; j++) inTablePreview[j] = true;
        }
        for (int[] dr : demoteRegions) {
            // Find the two column Xs for this region
            float dc1 = 0, dc2 = 0;
            boolean[] dcUsed = new boolean[columnXs.size()];
            for (int j = dr[0]; j <= dr[1]; j++) {
                for (StyledFragment f : lines.get(j).fragments()) {
                    for (int c = 0; c < columnXs.size(); c++) {
                        if (Math.abs(f.x() - columnXs.get(c)) <= X_TOLERANCE) { dcUsed[c] = true; break; }
                    }
                }
            }
            int duc = 0;
            for (int c = 0; c < columnXs.size(); c++) {
                if (dcUsed[c]) {
                    if (duc == 0) dc1 = columnXs.get(c);
                    else if (duc == 1) dc2 = columnXs.get(c);
                    duc++;
                }
            }
            if (duc >= 2) {
                // Expand up
                int expanded = 0;
                while (dr[0] > 0 && expanded < 3 && !inTablePreview[dr[0]-1]) {
                    StyledLine sl = lines.get(dr[0]-1);
                    boolean near = false;
                    for (StyledFragment f : sl.fragments()) {
                        if (Math.abs(f.x() - dc1) <= X_TOLERANCE * 3 || Math.abs(f.x() - dc2) <= X_TOLERANCE * 3) { near = true; break; }
                    }
                    if (near) { dr[0]--; expanded++; } else break;
                }
                // Expand down
                expanded = 0;
                while (dr[1] < lines.size()-1 && expanded < 3 && !inTablePreview[dr[1]+1]) {
                    StyledLine sl = lines.get(dr[1]+1);
                    boolean near = false;
                    for (StyledFragment f : sl.fragments()) {
                        if (Math.abs(f.x() - dc1) <= X_TOLERANCE * 3 || Math.abs(f.x() - dc2) <= X_TOLERANCE * 3) { near = true; break; }
                    }
                    if (near) { dr[1]++; expanded++; } else break;
                }
            }
        }

        // Step 6: Build content blocks
        boolean[] inTable = new boolean[lines.size()];
        for (int[] region : tableRegions) {
            for (int j = region[0]; j <= region[1]; j++) inTable[j] = true;
        }

        boolean[] inDemote = new boolean[lines.size()];
        for (int[] region : demoteRegions) {
            for (int j = region[0]; j <= region[1]; j++) inDemote[j] = true;
        }

        // Pre-compute demote blocks for each region
        Map<Integer, List<ContentBlock>> demoteBlocks = new HashMap<>();
        for (int[] region : demoteRegions) {
            demoteBlocks.put(region[0], buildDemoteBlocks(lines, region, columnXs, column));
        }

        List<ContentBlock> result = new ArrayList<>();
        List<StyledLine> textBuffer = new ArrayList<>();
        List<StyledLine> tableBuffer = new ArrayList<>();

        for (int j = 0; j < lines.size(); j++) {
            if (inDemote[j]) {
                if (demoteBlocks.containsKey(j)) {
                    if (!textBuffer.isEmpty()) {
                        result.addAll(linesToTextBlocks(textBuffer, column));
                        textBuffer.clear();
                    }
                    if (!tableBuffer.isEmpty()) {
                        result.addAll(buildTableBlock(tableBuffer, columnXs, column));
                        tableBuffer.clear();
                    }
                    result.addAll(demoteBlocks.get(j));
                }
                continue;
            }
            if (inTable[j]) {
                if (!textBuffer.isEmpty()) {
                    result.addAll(linesToTextBlocks(textBuffer, column));
                    textBuffer.clear();
                }
                tableBuffer.add(lines.get(j));
            } else {
                if (!tableBuffer.isEmpty()) {
                    result.addAll(buildTableBlock(tableBuffer, columnXs, column));
                    tableBuffer.clear();
                }
                textBuffer.add(lines.get(j));
            }
        }
        if (!tableBuffer.isEmpty()) result.addAll(buildTableBlock(tableBuffer, columnXs, column));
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
     * paragraph-like text (multi-word cells) to body paragraphs.
     */
    private boolean shouldDemoteToText(List<StyledLine> lines, int[] region, List<Float> columnXs) {
        int totalRows = region[1] - region[0] + 1;

        // Full-width dominant: if most rows have no column-level gap,
        // this is multiline text with rare columns, not a table.
        int fullWidthCount = 0;
        for (int j = region[0]; j <= region[1]; j++) {
            if (!hasTableStructure(lines.get(j))) fullWidthCount++;
        }
        if (totalRows >= 5 && fullWidthCount >= totalRows * 0.6) return true;

        if (totalRows > 10) return false;

        // Y-rhythm check: compute regularity of inter-line spacing.
        List<StyledLine> regionLines = new ArrayList<>();
        for (int j = region[0]; j <= region[1]; j++) regionLines.add(lines.get(j));
        boolean irregularYRhythm = !hasConsistentYRhythm(regionLines);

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
        for (int c = 0; c < columnXs.size(); c++) if (colUsed[c]) usedCount++;
        if (usedCount < 2) return false;

        int effectiveCols = 0;
        float prevSepX = -MIN_COLUMN_GAP;
        for (int c = 0; c < columnXs.size(); c++) {
            if (colUsed[c] && columnXs.get(c) - prevSepX >= MIN_COLUMN_GAP) {
                effectiveCols++;
                prevSepX = columnXs.get(c);
            }
        }
        if (effectiveCols >= 4) {
            int multiColRows = 0;
            for (int j = region[0]; j <= region[1]; j++) {
                int colsForRow = 0;
                for (float colX : columnXs) {
                    for (StyledFragment f : lines.get(j).fragments()) {
                        if (Math.abs(f.x() - colX) <= X_TOLERANCE) { colsForRow++; break; }
                    }
                }
                if (colsForRow >= 3) multiColRows++;
            }
            if (multiColRows >= totalRows * 0.3) return false;
        }
        // Y-rhythm soft signal for 2-column regions.
        if (effectiveCols == 2) {
            if (Y_RHYTHM_PROTECT_TABLES) {
                // Consistent rhythm → real table, protect from demotion.
                if (!irregularYRhythm) return false;
            } else {
                // Irregular rhythm → text-like, force demotion.
                if (irregularYRhythm) return true;
            }
        }
        return true;
    }

    private enum RegionClassification { TABLE, DEMOTE, TEXT }

    /**
     * Skeleton-based region classifier (for future use).
     */
    private RegionClassification classifyRegion(Skeleton skeleton, List<StyledLine> regionLines) {
        if (!skeleton.valid()) {
            if (regionLines.size() >= 10) return RegionClassification.TABLE;
            return RegionClassification.TEXT;
        }

        int logicalCols = skeleton.rows().stream()
                .mapToInt(r -> r.spans().size()).max().orElse(0);

        if (logicalCols == 2) {
            double leftMultiWord = computeLeftMultiWordFraction(regionLines, skeleton);
            if (leftMultiWord > 0.5) return RegionClassification.DEMOTE;
        }
        return RegionClassification.TABLE;
    }

    /**
     * Fraction of rows where the left column's combined text has > 1 word.
     */
    private double computeLeftMultiWordFraction(List<StyledLine> regionLines, Skeleton skeleton) {
        if (skeleton.gridX().size() < 3) return 0;
        float firstBoundary = skeleton.gridX().get(1);
        int multiWordCount = 0;
        int totalRows = 0;
        for (StyledLine line : regionLines) {
            if (line.fragments().isEmpty()) continue;
            totalRows++;
            StringBuilder leftText = new StringBuilder();
            for (StyledFragment f : line.fragments()) {
                if (f.x() < firstBoundary - X_TOLERANCE) {
                    if (leftText.length() > 0) leftText.append(' ');
                    leftText.append(f.text());
                }
            }
            String text = leftText.toString().strip();
            if (text.split("\\s+").length > 1) multiWordCount++;
        }
        return totalRows > 0 ? (double) multiWordCount / totalRows : 0;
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
        float prevY = lines.get(start).y();
        float avgSpacing = estimateSpacing(lines, start, start + 10);

        int expanded = 0;
        for (int j = start - 1; j >= 0 && expanded < 5; j--) {
            float gap = prevY - lines.get(j).y();
            if (gap > avgSpacing * LINE_GAP_FACTOR) break;
            if (startsAtColumn(lines.get(j), columnXs)) {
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
        float prevY = lines.get(end).y();
        float avgSpacing = estimateSpacing(lines, Math.max(0, end - 10), end);

        int expanded = 0;
        for (int j = end + 1; j < size && expanded < 5; j++) {
            float gap = lines.get(j).y() - prevY;
            if (gap > avgSpacing * LINE_GAP_FACTOR) break;
            if (startsAtColumn(lines.get(j), columnXs)) {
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

    /**
     * Compute Y-rhythm regularity: coefficient of variation of inter-line Y gaps.
     * Real tables have near-constant spacing (low CV). Justified text blocks
     * have variable spacing (high CV). Returns true if CV < threshold.
     * Soft signal — tables with multi-line cells can have irregular spacing.
     */
    boolean hasConsistentYRhythm(List<StyledLine> regionLines) {
        if (regionLines.size() < 4) return true;
        List<Float> gaps = new ArrayList<>();
        for (int i = 1; i < regionLines.size(); i++) {
            float gap = regionLines.get(i).y() - regionLines.get(i - 1).y();
            if (gap > 0 && gap < 50) gaps.add(gap);
        }
        if (gaps.size() < 3) return true;
        double mean = 0;
        for (float g : gaps) mean += g;
        mean /= gaps.size();
        if (mean <= 0) return true;
        double variance = 0;
        for (float g : gaps) variance += (g - mean) * (g - mean);
        variance /= gaps.size();
        double cv = Math.sqrt(variance) / mean;
        return cv < Y_RHYTHM_CV_THRESHOLD;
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
        List<Float> candidates = collectBoundaries(lines, isCoreRow, true, Math.max(MIN_TABLE_ROWS, 10));
        // Validate each candidate: keep only column Xs that appear in at least
        // 2 core rows. False boundaries from justified-text gaps have low
        // occupancy because word-start positions vary across lines.
        int coreCount = 0;
        for (boolean b : isCoreRow) if (b) coreCount++;
        if (coreCount < MIN_TABLE_ROWS) return List.of();

        List<Float> validated = new ArrayList<>();
        for (float colX : candidates) {
            int matchCount = 0;
            for (int i = 0; i < lines.size(); i++) {
                if (!isCoreRow[i]) continue;
                for (StyledFragment f : lines.get(i).fragments()) {
                    if (Math.abs(f.x() - colX) <= X_TOLERANCE) {
                        matchCount++;
                        break;
                    }
                }
            }
            if (matchCount >= 2) {
                validated.add(colX);
            }
        }
        // Dependency-based merge: if two boundaries B1, B2 are within MIN_COLUMN_GAP
        // and most lines with a fragment at B2 also have one at B1, then B2 is a
        // word-start within B1's column, not a separate column — remove B2.
        List<Float> merged = new ArrayList<>();
        for (float x : validated) {
            boolean isDependent = false;
            if (!merged.isEmpty()) {
                float prevX = merged.get(merged.size() - 1);
                if (x - prevX < MIN_COLUMN_GAP) {
                    int withB2 = 0, withBoth = 0;
                    for (int i = 0; i < lines.size(); i++) {
                        if (!isCoreRow[i]) continue;
                        boolean hasB1 = false, hasB2 = false;
                        for (StyledFragment f : lines.get(i).fragments()) {
                            if (Math.abs(f.x() - prevX) <= X_TOLERANCE) hasB1 = true;
                            if (Math.abs(f.x() - x) <= X_TOLERANCE) hasB2 = true;
                        }
                        if (hasB2) { withB2++; if (hasB1) withBoth++; }
                    }
                    if (withB2 > 0 && withBoth >= withB2 * 0.7f) isDependent = true;
                }
            }
            if (!isDependent) merged.add(x);
        }
        return merged;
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

    private final TableSkeleton skeletonBuilder = new TableSkeleton();

    private List<ContentBlock> buildTableBlock(List<StyledLine> tableLines, List<Float> columnXs, ColumnRegion column) {
        Skeleton skeleton = skeletonBuilder.build(tableLines, columnXs);
        if (!skeleton.valid()) {
            return List.of(buildTableBlockLegacy(tableLines, columnXs));
        }

        // Full-width dominant: if >80% of rows are full-width in the skeleton,
        // this is multiline text with inconsistent gaps, not a real table.
        int fullWidthCount = skeleton.fullWidthRows().size();
        if (tableLines.size() >= 5 && fullWidthCount >= tableLines.size() * 0.8) {
            return buildDemoteBlocks(tableLines, new int[]{0, tableLines.size() - 1}, columnXs, column);
        }

        // Skeleton-based 2-column demote: if logical columns == 2 and left column
        // is paragraph-like (multi-word), demote to text blocks.
        int logicalCols = skeleton.rows().stream()
                .mapToInt(r -> r.spans().size()).max().orElse(0);
        if (logicalCols == 2) {
            double leftMultiWord = computeLeftMultiWordFraction(tableLines, skeleton);
            if (leftMultiWord > 0.5) {
                return buildDemoteBlocks(tableLines, new int[]{0, tableLines.size() - 1}, columnXs, column);
            }
        }

        List<Float> gridX = skeleton.gridX();
        int gridColumnCount = gridX.size() - 1;

        // Grid column widths in points
        List<Float> columnWidths = new ArrayList<>();
        for (int gi = 0; gi < gridColumnCount; gi++) {
            columnWidths.add(gridX.get(gi + 1) - gridX.get(gi));
        }

        // Build rows with gridSpan info
        List<List<TableCell>> rows = new ArrayList<>();
        for (int ri = 0; ri < tableLines.size(); ri++) {
            StyledLine line = tableLines.get(ri);
            SkeletonRow skelRow = skeleton.rows().get(ri);
            rows.add(buildSkeletonRow(line, skelRow, gridX));
        }

        // vMerge post-pass: detect consecutive rows where cell is empty but
        // the same column in the previous row has text
        detectVMerge(rows);

        return List.of(new ContentBlock.TableBlock(new TableData(rows, columnWidths, gridColumnCount)));
    }

    /**
     * Build a row from skeleton cells: assign fragments to cells by X range,
     * set gridSpan on each TableCell.
     */
    private List<TableCell> buildSkeletonRow(StyledLine line, SkeletonRow skelRow,
                                              List<Float> gridX) {
        List<TableCell> row = new ArrayList<>();
        for (SkeletonCell skelCell : skelRow.cells()) {
            float cellLeft = gridX.get(skelCell.startCol());
            float cellRight = gridX.get(skelCell.endCol());

            StringBuilder text = new StringBuilder();
            StyledFragment firstFrag = null;
            for (StyledFragment f : line.fragments()) {
                float fragLeft = f.x();
                float fragRight = f.x() + f.width();
                // Fragment belongs to this cell if its center is within [cellLeft, cellRight)
                float fragCenter = (fragLeft + fragRight) / 2.0f;
                if (fragCenter >= cellLeft - X_TOLERANCE && fragCenter < cellRight - X_TOLERANCE * 0.5f) {
                    if (text.length() > 0) text.append(' ');
                    text.append(f.text());
                    if (firstFrag == null) firstFrag = f;
                }
            }

            String cellText = text.toString();
            if (firstFrag != null) {
                row.add(new TableCell(cellText, firstFrag.fontName(), firstFrag.fontSize(),
                        firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                        cellLeft, cellRight - cellLeft, line.y(),
                        skelCell.gridSpan(), null));
            } else {
                row.add(new TableCell("", "Arial", 9, false, false, "000000",
                        cellLeft, cellRight - cellLeft, line.y(),
                        skelCell.gridSpan(), null));
            }
        }
        return row;
    }

    /**
     * Detect vMerge: consecutive rows where a cell is empty but the same
     * column position in the previous row has text.
     */
    private void detectVMerge(List<List<TableCell>> rows) {
        for (int r = 1; r < rows.size(); r++) {
            List<TableCell> prevRow = rows.get(r - 1);
            List<TableCell> currRow = rows.get(r);
            // Match cells by startCol (x position) and gridSpan
            for (int cc = 0; cc < currRow.size(); cc++) {
                TableCell curr = currRow.get(cc);
                if (!curr.text().isEmpty()) continue;
                for (int pc = 0; pc < prevRow.size(); pc++) {
                    TableCell prev = prevRow.get(pc);
                    if (prev.text().isEmpty()) continue;
                    if (Math.abs(prev.x() - curr.x()) <= X_TOLERANCE &&
                        prev.gridSpan() == curr.gridSpan()) {
                        // vMerge: mark prev as restart, curr as continue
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

    /** Legacy table building (fallback when skeleton is invalid). */
    private ContentBlock.TableBlock buildTableBlockLegacy(List<StyledLine> tableLines, List<Float> columnXs) {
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
            rows.add(buildRowLegacy(line, usedColumns));
        }

        List<Float> columnWidths = new ArrayList<>();
        for (int c = 0; c < usedColumns.size(); c++) {
            float left = usedColumns.get(c);
            float right = (c < usedColumns.size() - 1) ? usedColumns.get(c + 1) : left + 200;
            columnWidths.add(right - left);
        }

        return new ContentBlock.TableBlock(new TableData(rows, columnWidths));
    }

    private List<TableCell> buildRowLegacy(StyledLine line, List<Float> columnXs) {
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

    /**
     * Strip trailing spaces from a fragment's text (justify-padding cleanup).
     * Returns the same fragment if no trailing spaces.
     */
    private StyledFragment rstripFragment(StyledFragment f) {
        String t = f.text();
        if (t == null || t.isEmpty() || !t.endsWith(" ")) return f;
        String stripped = t.stripTrailing();
        return new StyledFragment(stripped, f.fontName(), f.fontSize(),
                f.bold(), f.italic(), f.color(), f.x(), f.width());
    }

    /**
     * Build separate paragraph blocks for left and right columns of a demote region.
     * Splits each line's fragments by boundaryX, merges each column independently.
     */
    private List<ContentBlock> buildDemoteBlocks(List<StyledLine> lines, int[] region,
                                                  List<Float> columnXs, ColumnRegion column) {
        // Find the two used column Xs in this region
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
        float firstColX = 0;
        float secondColX = 0;
        int usedCount = 0;
        for (int c = 0; c < columnXs.size(); c++) {
            if (colUsed[c]) {
                if (usedCount == 0) firstColX = columnXs.get(c);
                secondColX = columnXs.get(c); // keep updating — last used column is the right one
                usedCount++;
            }
        }
        if (usedCount < 2) {
            // Fallback: treat as regular text (with rstrip)
            List<StyledLine> regionLines = new ArrayList<>();
            for (int j = region[0]; j <= region[1]; j++) regionLines.add(lines.get(j));
            return linesToTextBlocks(rstripLines(regionLines), column);
        }

        // Compute boundaryX: use midpoint between the two column Xs as fallback
        float boundaryX = (firstColX + secondColX) / 2.0f;

        // Detect full-width lines (headings that span both columns) and output them
        // as separate paragraphs before the column-split content.
        List<ContentBlock> fullWidthBlocks = new ArrayList<>();
        Set<Integer> fullWidthIndices = new HashSet<>();
        for (int j = region[0]; j <= region[1]; j++) {
            StyledLine line = lines.get(j);
            if (line.fragments().isEmpty()) continue;
            float startX = line.fragments().get(0).x();
            float endX = line.fragments().get(line.fragments().size() - 1).x()
                       + line.fragments().get(line.fragments().size() - 1).width();
            boolean startsAtLeft = Math.abs(startX - firstColX) <= X_TOLERANCE;
            boolean spansToRight = endX >= secondColX - X_TOLERANCE * 2;
            boolean hasLargeGap = false;
            for (int k = 1; k < line.fragments().size(); k++) {
                float prevEnd = line.fragments().get(k - 1).x() + line.fragments().get(k - 1).width();
                if (line.fragments().get(k).x() - prevEnd >= MIN_COLUMN_GAP) {
                    hasLargeGap = true;
                    break;
                }
            }
            if (startsAtLeft && spansToRight && !hasLargeGap) {
                fullWidthIndices.add(j);
                List<StyledFragment> rstripped = new ArrayList<>();
                for (StyledFragment f : line.fragments()) rstripped.add(rstripFragment(f));
                StyledLine rsLine = new StyledLine(rstripped, line.startX(), line.endX(), line.y());
                fullWidthBlocks.addAll(splitParagraphBlockAtMarker(
                    new Paragraph(List.of(rsLine), TextAlignment.LEFT, 0, false, false)));
            } else if (startsAtLeft && hasLargeGap) {
                // Heading line with large gap but both sides are short text
                int splitK = -1;
                float maxG = 0;
                for (int k = 1; k < line.fragments().size(); k++) {
                    float prevEnd = line.fragments().get(k - 1).x() + line.fragments().get(k - 1).width();
                    float g = line.fragments().get(k).x() - prevEnd;
                    if (g > maxG) { maxG = g; splitK = k; }
                }
                if (splitK > 0) {
                    int leftLen = 0;
                    for (int k = 0; k < splitK; k++) {
                        String t = line.fragments().get(k).text();
                        if (t != null) leftLen += t.length();
                    }
                    int rightLen = 0;
                    for (int k = splitK; k < line.fragments().size(); k++) {
                        String t = line.fragments().get(k).text();
                        if (t != null) rightLen += t.length();
                    }
                    if (leftLen <= 60 && rightLen <= 60) {
                        fullWidthIndices.add(j);
                        List<StyledFragment> rstripped = new ArrayList<>();
                        for (StyledFragment f : line.fragments()) rstripped.add(rstripFragment(f));
                        StyledLine rsLine = new StyledLine(rstripped, line.startX(), line.endX(), line.y());
                        fullWidthBlocks.addAll(splitParagraphBlockAtMarker(
                            new Paragraph(List.of(rsLine), TextAlignment.LEFT, 0, false, false)));
                    }
                }
            }
        }

        // Split each line into left and right StyledLines using the largest gap
        List<StyledLine> leftLines = new ArrayList<>();
        List<StyledLine> rightLines = new ArrayList<>();
        for (int j = region[0]; j <= region[1]; j++) {
            if (fullWidthIndices.contains(j)) continue;
            StyledLine line = lines.get(j);
            List<StyledFragment> frags = line.fragments();
            List<StyledFragment> leftFrags = new ArrayList<>();
            List<StyledFragment> rightFrags = new ArrayList<>();

            // Find the largest inter-fragment gap
            int splitIdx = -1;
            float maxGap = 0;
            for (int k = 1; k < frags.size(); k++) {
                float prevEnd = frags.get(k - 1).x() + frags.get(k - 1).width();
                float gap = frags.get(k).x() - prevEnd;
                if (gap > maxGap) {
                    maxGap = gap;
                    splitIdx = k;
                }
            }

            if (maxGap >= MIN_COLUMN_GAP && splitIdx > 0) {
                // Split at the largest gap
                for (int k = 0; k < splitIdx; k++) leftFrags.add(rstripFragment(frags.get(k)));
                for (int k = splitIdx; k < frags.size(); k++) rightFrags.add(rstripFragment(frags.get(k)));
            } else {
                // No column gap found: all fragments belong to one column.
                // Determine which column by checking if any fragment starts near secondColX.
                boolean hasRight = false;
                for (StyledFragment f : frags) {
                    if (Math.abs(f.x() - secondColX) <= X_TOLERANCE * 3) {
                        hasRight = true;
                        break;
                    }
                }
                if (hasRight) {
                    for (StyledFragment f : frags) rightFrags.add(rstripFragment(f));
                } else {
                    for (StyledFragment f : frags) leftFrags.add(rstripFragment(f));
                }
            }
            if (!leftFrags.isEmpty()) {
                float sx = leftFrags.get(0).x();
                float ex = leftFrags.get(leftFrags.size() - 1).x() + leftFrags.get(leftFrags.size() - 1).width();
                leftLines.add(new StyledLine(leftFrags, sx, ex, line.y()));
            }
            if (!rightFrags.isEmpty()) {
                float sx = rightFrags.get(0).x();
                float ex = rightFrags.get(rightFrags.size() - 1).x() + rightFrags.get(rightFrags.size() - 1).width();
                rightLines.add(new StyledLine(rightFrags, sx, ex, line.y()));
            }
        }

        // Create sub-column regions for correct alignment/indent detection
        float rightEndX = column.x1();
        for (StyledLine rl : rightLines) {
            rightEndX = Math.max(rightEndX, rl.endX());
        }
        ColumnRegion leftCol = new ColumnRegion(firstColX, boundaryX, column.y0(), column.y1());
        ColumnRegion rightCol = new ColumnRegion(boundaryX, rightEndX, column.y0(), column.y1());

        // Merge each stream independently
        ParagraphMerger merger = new ParagraphMerger();
        List<Paragraph> leftParas = merger.merge(leftLines, leftCol);
        List<Paragraph> rightParas = merger.merge(rightLines, rightCol);

        // Output: BLOCKS order — group by Y-gap in original lines, within each block L first then R
        List<ContentBlock> blocks = new ArrayList<>();
        // Compute average spacing from original region lines
        float avgSpacing = 14.0f;
        int spacingCount = 0;
        float spacingTotal = 0;
        for (int j = region[0] + 1; j <= region[1]; j++) {
            float g = lines.get(j).y() - lines.get(j-1).y();
            if (g > 0 && g < 50) { spacingTotal += g; spacingCount++; }
        }
        if (spacingCount > 0) avgSpacing = spacingTotal / spacingCount;
        float blockGapThreshold = avgSpacing * 1.8f;

        // Compute block boundary Y values from original lines
        List<Float> blockBoundaries = new ArrayList<>();
        blockBoundaries.add(lines.get(region[0]).y());
        for (int j = region[0] + 1; j <= region[1]; j++) {
            float gap = lines.get(j).y() - lines.get(j-1).y();
            if (gap > blockGapThreshold) {
                blockBoundaries.add(lines.get(j).y());
            }
        }
        int numBlocks = blockBoundaries.size();

        // Assign each paragraph to a block
        int[] leftBlock = new int[leftParas.size()];
        int[] rightBlock = new int[rightParas.size()];
        for (int k = 0; k < leftParas.size(); k++) {
            float y = leftParas.get(k).lines().get(0).y();
            leftBlock[k] = 0;
            for (int b = 1; b < numBlocks; b++) {
                if (y >= blockBoundaries.get(b) - blockGapThreshold * 0.5f) leftBlock[k] = b;
            }
        }
        for (int k = 0; k < rightParas.size(); k++) {
            float y = rightParas.get(k).lines().get(0).y();
            rightBlock[k] = 0;
            for (int b = 1; b < numBlocks; b++) {
                if (y >= blockBoundaries.get(b) - blockGapThreshold * 0.5f) rightBlock[k] = b;
            }
        }

        // Merge left paragraphs across block boundaries when the previous paragraph
        // does not end with a sentence terminator — it's a continuation split by
        // right-column content filling the visual gap.
        List<Paragraph> mergedLeftParas = new ArrayList<>();
        int[] mergedLeftBlock = new int[leftParas.size()];
        for (int k = 0; k < leftParas.size(); k++) {
            if (!mergedLeftParas.isEmpty()) {
                Paragraph prev = mergedLeftParas.get(mergedLeftParas.size() - 1);
                StyledLine prevLastLine = prev.lines().get(prev.lines().size() - 1);
                String prevLastText = prevLastLine.fragments().isEmpty() ? null
                    : prevLastLine.fragments().get(prevLastLine.fragments().size() - 1).text();
                boolean prevEndsWithTerminator = prevLastText != null && !prevLastText.isEmpty()
                    && ".;:?!".indexOf(prevLastText.charAt(prevLastText.length() - 1)) >= 0;
                if (!prevEndsWithTerminator) {
                    List<StyledLine> combinedLines = new ArrayList<>(prev.lines());
                    combinedLines.addAll(leftParas.get(k).lines());
                    Paragraph merged = new Paragraph(combinedLines, prev.alignment(),
                        prev.leftIndent(), prev.isListItem(), prev.isNumbered(),
                        prev.numberPrefix(), prev.numberStart());
                    mergedLeftParas.set(mergedLeftParas.size() - 1, merged);
                    continue;
                }
            }
            mergedLeftParas.add(leftParas.get(k));
            mergedLeftBlock[mergedLeftParas.size() - 1] = leftBlock[k];
        }
        leftParas = mergedLeftParas;
        leftBlock = mergedLeftBlock;

        // Output: for each block, left paras first then right paras
        for (int b = 0; b < numBlocks; b++) {
            for (int k = 0; k < leftParas.size(); k++) {
                if (leftBlock[k] == b) {
                    blocks.add(new ContentBlock.ParagraphBlock(leftParas.get(k)));
                }
            }
            for (int k = 0; k < rightParas.size(); k++) {
                if (rightBlock[k] == b) {
                    blocks.add(new ContentBlock.ParagraphBlock(rightParas.get(k)));
                }
            }
        }
        List<ContentBlock> result = new ArrayList<>(fullWidthBlocks);
        result.addAll(blocks);
        return result;
    }

    /** Strip trailing spaces from all fragments in each line. */
    private List<StyledLine> rstripLines(List<StyledLine> lines) {
        List<StyledLine> result = new ArrayList<>();
        for (StyledLine line : lines) {
            List<StyledFragment> rstripped = new ArrayList<>();
            for (StyledFragment f : line.fragments()) rstripped.add(rstripFragment(f));
            result.add(new StyledLine(rstripped, line.startX(), line.endX(), line.y()));
        }
        return result;
    }

    private List<ContentBlock> linesToTextBlocks(List<StyledLine> lines, ColumnRegion column) {
        List<StyledLine> cleanLines = rstripLines(lines);
        cleanLines = splitLinesAtMidMarkers(cleanLines);
        List<ContentBlock> split = tryAlignedGutterSplit(cleanLines, column);
        if (split != null) return split;

        ParagraphMerger merger = new ParagraphMerger();
        List<Paragraph> paragraphs = merger.merge(cleanLines, column);
        List<ContentBlock> blocks = new ArrayList<>();
        for (Paragraph p : paragraphs) {
            blocks.add(new ContentBlock.ParagraphBlock(p));
        }
        return blocks;
    }

    /**
     * Split lines that contain a bullet marker in the middle of their combined text.
     * This prevents gutter-stitched lines (where a bullet from a second column
     * item ends up mid-text) from being rendered as a single paragraph with
     * a literal marker. After splitting, ParagraphMerger sees the marker at
     * the start of the second line and creates a paragraph break.
     */
    private List<StyledLine> splitLinesAtMidMarkers(List<StyledLine> lines) {
        String[] bulletMarkers = {"\u2022", "\u25A0", "\u2023", "\u00B7", "\u25CB"};
        List<StyledLine> result = new ArrayList<>();
        for (StyledLine line : lines) {
            StringBuilder sb = new StringBuilder();
            for (StyledFragment f : line.fragments()) {
                if (f.text() != null) sb.append(f.text());
            }
            String combined = sb.toString().stripLeading();

            int markerIdx = -1;
            String markerStr = null;
            for (String m : bulletMarkers) {
                int idx = combined.indexOf(m, 1);
                if (idx > 0 && (markerIdx < 0 || idx < markerIdx)) {
                    markerIdx = idx;
                    markerStr = m;
                }
            }

            if (markerIdx < 0) {
                result.add(line);
                continue;
            }

            String beforeText = combined.substring(0, markerIdx).stripTrailing();
            String afterText = combined.substring(markerIdx + markerStr.length()).stripLeading();
            StyledFragment firstFrag = line.fragments().get(0);

            if (!beforeText.isEmpty()) {
                StyledFragment beforeFrag = new StyledFragment(
                        beforeText, firstFrag.fontName(), firstFrag.fontSize(),
                        firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                        firstFrag.x(), firstFrag.width());
                result.add(new StyledLine(List.of(beforeFrag),
                        line.startX(), line.endX(), line.y()));
            }
            if (!afterText.isEmpty()) {
                String withMarker = markerStr + " " + afterText;
                StyledFragment afterFrag = new StyledFragment(
                        withMarker, firstFrag.fontName(), firstFrag.fontSize(),
                        firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                        firstFrag.x(), firstFrag.width());
                result.add(new StyledLine(List.of(afterFrag),
                        line.startX(), line.endX(), line.y()));
            }
        }
        return result;
    }

    /**
     * Two-column text without table-grade gaps (e.g. small-print rules
     * excerpts with ~5-10pt gutters): when a long run of lines shares a
     * narrow vertical whitespace channel, split the run into left/right
     * streams (column-flow reading order, like the etalon's multi-column
     * sections) so numbered clauses start their own paragraphs.
     * Returns null when no aligned gutter is found.
     */
    private List<ContentBlock> tryAlignedGutterSplit(List<StyledLine> lines, ColumnRegion column) {
        if (lines.size() < MIN_GUTTER_RUN) return null;

        // Vote for gap channels: every inter-fragment gap >= GUTTER_MIN_GAP
        // votes for the start X of the right-hand fragment.
        Map<Integer, boolean[]> votes = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            List<StyledFragment> frags = lines.get(i).fragments();
            for (int k = 1; k < frags.size(); k++) {
                float prevEnd = frags.get(k - 1).x() + frags.get(k - 1).width();
                float gap = frags.get(k).x() - prevEnd;
                if (gap < GUTTER_MIN_GAP) continue;
                int bin = Math.round(frags.get(k).x() / GUTTER_CHANNEL);
                votes.computeIfAbsent(bin, b -> new boolean[lines.size()])[i] = true;
            }
        }

        // Find the longest qualifying window of consecutive lines per channel
        int bestBin = -1, bestStart = -1, bestEnd = -1, bestLen = 0;
        for (var entry : votes.entrySet()) {
            boolean[] flags = entry.getValue();
            int misses = 0, hits = 0, s = 0;
            for (int e2 = 0; e2 < flags.length; e2++) {
                if (flags[e2]) hits++; else misses++;
                while (misses > MAX_GUTTER_RUN_MISSES) {
                    if (flags[s]) hits--; else misses--;
                    s++;
                }
                int len = e2 - s + 1;
                if (len >= MIN_GUTTER_RUN && hits >= GUTTER_SUPPORT * len && len > bestLen) {
                    bestLen = len;
                    bestBin = entry.getKey();
                    bestStart = s;
                    bestEnd = e2;
                }
            }
        }
        if (bestBin < 0) return null;

        // Median gap position of the winning channel within the window
        List<Float> xs = new ArrayList<>();
        for (int j = bestStart; j <= bestEnd; j++) {
            List<StyledFragment> frags = lines.get(j).fragments();
            for (int k = 1; k < frags.size(); k++) {
                float prevEnd = frags.get(k - 1).x() + frags.get(k - 1).width();
                if (frags.get(k).x() - prevEnd >= GUTTER_MIN_GAP
                        && Math.round(frags.get(k).x() / GUTTER_CHANNEL) == bestBin) {
                    xs.add(frags.get(k).x());
                }
            }
        }
        if (xs.isEmpty()) return null;
        xs.sort(Float::compare);
        float gutterX = xs.get(xs.size() / 2);

        // Both sides must carry text (else it is a one-sided region edge)
        int leftSide = 0, rightSide = 0;
        for (int j = bestStart; j <= bestEnd; j++) {
            List<StyledFragment> frags = lines.get(j).fragments();
            if (frags.isEmpty()) continue;
            float minCenter = Float.MAX_VALUE, maxCenter = -Float.MAX_VALUE;
            for (StyledFragment f : frags) {
                float c = f.x() + f.width() / 2.0f;
                minCenter = Math.min(minCenter, c);
                maxCenter = Math.max(maxCenter, c);
            }
            if (minCenter < gutterX - 2) leftSide++;
            if (maxCenter >= gutterX + 2) rightSide++;
        }
        if (leftSide < 5 || rightSide < 5) return null;

        // Split the run into left/right streams (a fragment spanning the
        // channel keeps the whole line as a full-width paragraph between
        // the streams)
        List<StyledLine> leftLines = new ArrayList<>();
        List<StyledLine> rightLines = new ArrayList<>();
        List<StyledLine> middleLines = new ArrayList<>();
        for (int j = bestStart; j <= bestEnd; j++) {
            StyledLine line = lines.get(j);
            List<StyledFragment> leftFrags = new ArrayList<>();
            List<StyledFragment> rightFrags = new ArrayList<>();
            boolean crosses = false;
            for (StyledFragment f : line.fragments()) {
                float center = f.x() + f.width() / 2.0f;
                if (f.x() < gutterX - 1.0f && f.x() + f.width() > gutterX + 1.0f) {
                    crosses = true;
                    break;
                }
                if (center < gutterX) leftFrags.add(f);
                else rightFrags.add(f);
            }
            if (crosses) {
                middleLines.add(line);
                continue;
            }
            if (!leftFrags.isEmpty()) leftLines.add(subLine(leftFrags, line.y()));
            if (!rightFrags.isEmpty()) rightLines.add(subLine(rightFrags, line.y()));
        }

        List<ContentBlock> result = new ArrayList<>();
        if (bestStart > 0) {
            result.addAll(linesToTextBlocks(lines.subList(0, bestStart), column));
        }
        ColumnRegion leftCol = new ColumnRegion(column.x0(), gutterX, column.y0(), column.y1());
        ColumnRegion rightCol = new ColumnRegion(gutterX, column.x1(), column.y0(), column.y1());
        ParagraphMerger merger = new ParagraphMerger();
        for (Paragraph p : merger.merge(leftLines, leftCol)) {
            result.add(new ContentBlock.ParagraphBlock(p));
        }
        for (StyledLine ml : middleLines) {
            result.addAll(splitMiddleLineAtMarker(ml));
        }
        for (Paragraph p : merger.merge(rightLines, rightCol)) {
            result.add(new ContentBlock.ParagraphBlock(p));
        }
        if (bestEnd + 1 < lines.size()) {
            result.addAll(linesToTextBlocks(lines.subList(bestEnd + 1, lines.size()), column));
        }
        return result;
    }

    private StyledLine subLine(List<StyledFragment> frags, float y) {
        float sx = frags.get(0).x();
        float ex = frags.get(frags.size() - 1).x() + frags.get(frags.size() - 1).width();
        return new StyledLine(frags, sx, ex, y);
    }

    /**
     * Split a middle line at the first bullet marker found in its combined text.
     * If no marker is found in the middle, return a single ParagraphBlock.
     * If a marker is found, the text before becomes a plain paragraph and the
     * text from the marker onward becomes a separate paragraph (which
     * ListDetector.detectLists will detect and strip the marker).
     */
    private List<ContentBlock> splitMiddleLineAtMarker(StyledLine line) {
        StringBuilder sb = new StringBuilder();
        for (StyledFragment f : line.fragments()) {
            if (f.text() != null) sb.append(f.text());
        }
        String combined = sb.toString().stripLeading();

        int markerIdx = -1;
        String markerStr = null;
        String[] bulletMarkers = {"\u2022", "\u25A0", "\u2023", "\u00B7", "\u25CB"};
        for (String m : bulletMarkers) {
            int idx = combined.indexOf(m, 1);
            if (idx > 0 && (markerIdx < 0 || idx < markerIdx)) {
                markerIdx = idx;
                markerStr = m;
            }
        }

        if (markerIdx < 0) {
            return List.of(new ContentBlock.ParagraphBlock(
                    new Paragraph(List.of(line), TextAlignment.LEFT, 0, false, false)));
        }

        String beforeText = combined.substring(0, markerIdx).stripTrailing();
        String afterText = combined.substring(markerIdx + markerStr.length()).stripLeading();

        List<ContentBlock> blocks = new ArrayList<>();

        if (!beforeText.isEmpty()) {
            StyledFragment firstFrag = line.fragments().get(0);
            StyledFragment beforeFrag = new StyledFragment(
                    beforeText, firstFrag.fontName(), firstFrag.fontSize(),
                    firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                    firstFrag.x(), firstFrag.width());
            StyledLine beforeLine = new StyledLine(List.of(beforeFrag),
                    line.startX(), line.endX(), line.y());
            blocks.add(new ContentBlock.ParagraphBlock(
                    new Paragraph(List.of(beforeLine), TextAlignment.LEFT, 0, false, false)));
        }

        if (!afterText.isEmpty()) {
            StyledFragment firstFrag = line.fragments().get(0);
            String withMarker = markerStr + " " + afterText;
            StyledFragment afterFrag = new StyledFragment(
                    withMarker, firstFrag.fontName(), firstFrag.fontSize(),
                    firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                    firstFrag.x(), firstFrag.width());
            StyledLine afterLine = new StyledLine(List.of(afterFrag),
                    line.startX(), line.endX(), line.y());
            blocks.add(new ContentBlock.ParagraphBlock(
                    new Paragraph(List.of(afterLine), TextAlignment.LEFT, 0, false, false)));
        }

        return blocks;
    }

    /**
     * Split a paragraph at the first bullet marker found in the middle of its
     * combined text. Used for full-width lines in demote blocks that may contain
     * a stitched bullet marker from two-column text.
     */
    private List<ContentBlock> splitParagraphBlockAtMarker(Paragraph para) {
        StringBuilder sb = new StringBuilder();
        for (StyledLine sl : para.lines()) {
            for (StyledFragment f : sl.fragments()) {
                if (f.text() != null) sb.append(f.text());
            }
        }
        String combined = sb.toString().stripLeading();

        int markerIdx = -1;
        String markerStr = null;
        String[] bulletMarkers = {"\u2022", "\u25A0", "\u2023", "\u00B7", "\u25CB"};
        for (String m : bulletMarkers) {
            int idx = combined.indexOf(m, 1);
            if (idx > 0 && (markerIdx < 0 || idx < markerIdx)) {
                markerIdx = idx;
                markerStr = m;
            }
        }

        if (markerIdx < 0) {
            return List.of(new ContentBlock.ParagraphBlock(para));
        }

        String beforeText = combined.substring(0, markerIdx).stripTrailing();
        String afterText = combined.substring(markerIdx + markerStr.length()).stripLeading();

        List<ContentBlock> blocks = new ArrayList<>();
        StyledFragment firstFrag = para.lines().get(0).fragments().get(0);

        if (!beforeText.isEmpty()) {
            StyledFragment beforeFrag = new StyledFragment(
                    beforeText, firstFrag.fontName(), firstFrag.fontSize(),
                    firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                    firstFrag.x(), firstFrag.width());
            StyledLine beforeLine = new StyledLine(List.of(beforeFrag),
                    para.lines().get(0).startX(), para.lines().get(0).endX(), para.lines().get(0).y());
            blocks.add(new ContentBlock.ParagraphBlock(
                    new Paragraph(List.of(beforeLine), TextAlignment.LEFT, 0, false, false)));
        }

        if (!afterText.isEmpty()) {
            String withMarker = markerStr + " " + afterText;
            StyledFragment afterFrag = new StyledFragment(
                    withMarker, firstFrag.fontName(), firstFrag.fontSize(),
                    firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                    firstFrag.x(), firstFrag.width());
            StyledLine afterLine = new StyledLine(List.of(afterFrag),
                    para.lines().get(0).startX(), para.lines().get(0).endX(), para.lines().get(0).y());
            blocks.add(new ContentBlock.ParagraphBlock(
                    new Paragraph(List.of(afterLine), TextAlignment.LEFT, 0, false, false)));
        }

        return blocks;
    }
}
