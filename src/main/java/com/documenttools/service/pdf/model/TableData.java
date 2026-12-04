package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * TableData — a detected table region, represented as rows of cells
 * with optional column widths (in points) and grid column count.
 * gridColumnCount may differ from the max cells per row when gridSpans
 * are used (grid columns = union of all vertical boundaries).
 */
public record TableData(
        List<List<TableCell>> rows,
        List<Float> columnWidths,
        int gridColumnCount
) {
    /** Legacy constructor without column widths. */
    public TableData(List<List<TableCell>> rows) {
        this(rows, List.of(), 0);
    }

    /** Constructor without gridColumnCount (defaults to columnWidths.size()). */
    public TableData(List<List<TableCell>> rows, List<Float> columnWidths) {
        this(rows, columnWidths, columnWidths.size());
    }
}
