package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.PageBlock;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TableCell;
import com.documenttools.service.pdf.model.TableData;

import java.util.ArrayList;
import java.util.List;

/**
 * TableDetector — Analyzes styled lines from a PDF page to detect tabular
 * structures and split the page into sequential text and table blocks.
 *
 * Detection heuristic: if 4+ consecutive lines have fragments that start at
 * consistent X positions (within tolerance), they are classified as a table.
 * Requires significant inter-fragment gaps to distinguish tables from
 * normal text with multiple fragments.
 */
public class TableDetector {

    private static final float COLUMN_TOLERANCE = 3.0f;
    private static final int MIN_TABLE_ROWS = 6;
    private static final int MIN_TABLE_COLS = 2;
    private static final float MIN_COLUMN_GAP = 50.0f;

    /**
     * Split a page's styled lines into sequential text and table blocks.
     */
    public List<PageBlock> detect(List<StyledLine> lines) {
        if (lines.isEmpty()) return List.of();

        List<PageBlock> blocks = new ArrayList<>();
        List<StyledLine> textBuffer = new ArrayList<>();
        int i = 0;

        while (i < lines.size()) {
            TableDetectionResult result = tryDetectTable(lines, i);

            if (result != null) {
                if (!textBuffer.isEmpty()) {
                    blocks.add(new PageBlock.TextBlock(new ArrayList<>(textBuffer)));
                    textBuffer.clear();
                }
                blocks.add(new PageBlock.TableBlock(result.table()));
                i = result.endLine() + 1;
            } else {
                textBuffer.add(lines.get(i));
                i++;
            }
        }

        if (!textBuffer.isEmpty()) {
            blocks.add(new PageBlock.TextBlock(textBuffer));
        }
        return blocks;
    }

    private TableDetectionResult tryDetectTable(List<StyledLine> lines, int startIndex) {
        if (startIndex + MIN_TABLE_ROWS > lines.size()) return null;

        StyledLine firstLine = lines.get(startIndex);
        if (firstLine.fragments().size() < MIN_TABLE_COLS) return null;

        // Collect column X positions from the first line's fragment positions
        List<Float> columnXs = new ArrayList<>();
        for (StyledFragment f : firstLine.fragments()) {
            columnXs.add(f.x());
        }

        // Verify there are significant gaps between columns
        if (!hasSignificantGaps(firstLine)) return null;

        // Find consecutive lines that align with these columns
        int endIndex = startIndex;
        List<StyledLine> tableLines = new ArrayList<>();

        for (int j = startIndex; j < lines.size(); j++) {
            StyledLine line = lines.get(j);
            if (matchesColumns(line, columnXs)) {
                tableLines.add(line);
                endIndex = j;
            } else {
                break;
            }
        }

        if (tableLines.size() < MIN_TABLE_ROWS) return null;

        TableData table = buildTable(tableLines, columnXs);
        return new TableDetectionResult(table, endIndex);
    }

    /**
     * Check if a line has significant gaps between fragments (indicating columns).
     */
    private boolean hasSignificantGaps(StyledLine line) {
        List<StyledFragment> frags = line.fragments();
        for (int i = 1; i < frags.size(); i++) {
            float prevEnd = frags.get(i - 1).x() + frags.get(i - 1).width();
            float gap = frags.get(i).x() - prevEnd;
            if (gap >= MIN_COLUMN_GAP) return true;
        }
        return false;
    }

    /**
     * Check if a line's fragments align with the expected column positions.
     * Requires at least 2 fragments starting near known column positions.
     */
    private boolean matchesColumns(StyledLine line, List<Float> columnXs) {
        if (line.fragments().isEmpty()) return false;

        // Must start near the first column
        if (Math.abs(line.startX() - columnXs.get(0)) > COLUMN_TOLERANCE) return false;

        // Check that at least 2 fragments start near known column positions
        int matchedCols = 0;
        for (StyledFragment f : line.fragments()) {
            for (float colX : columnXs) {
                if (Math.abs(f.x() - colX) <= COLUMN_TOLERANCE) {
                    matchedCols++;
                    break;
                }
            }
        }

        return matchedCols >= MIN_TABLE_COLS;
    }

    /**
     * Build a TableData from the detected table lines.
     * Uses column X positions to assign fragments to columns.
     */
    private TableData buildTable(List<StyledLine> tableLines, List<Float> columnXs) {
        int numCols = columnXs.size();

        List<List<TableCell>> rows = new ArrayList<>();
        for (StyledLine line : tableLines) {
            List<TableCell> row = new ArrayList<>();

            // Assign each fragment to the nearest column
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

            for (int c = 0; c < numCols; c++) {
                if (cellTexts[c] != null) {
                    StyledFragment f = cellFrags[c];
                    row.add(new TableCell(cellTexts[c], f.fontName(), f.fontSize(),
                            f.bold(), f.italic(), f.color()));
                } else {
                    row.add(new TableCell("", "Arial", 9, false, false, "000000"));
                }
            }
            rows.add(row);
        }
        return new TableData(rows);
    }

    private record TableDetectionResult(TableData table, int endLine) {}
}
