package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * TableData — a detected table region, represented as rows of cells
 * with optional column widths (in points).
 */
public record TableData(
        List<List<TableCell>> rows,
        List<Float> columnWidths
) {
    /** Legacy constructor without column widths. */
    public TableData(List<List<TableCell>> rows) {
        this(rows, List.of());
    }
}
