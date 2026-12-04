package com.documenttools.quality;

import com.documenttools.service.WordService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GridScoreTest — measures table skeleton quality by comparing the generated
 * DOCX's table topology (gridColumnCount + span patterns) against the etalon
 * in tmp/grid_etalon.json. GridScore > 0.2 is the acceptance threshold.
 */
class GridScoreTest {

    @Test
    void gridScoreAboveThreshold() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        Path pdfPath = projectRoot.resolve("tmp/from.pdf");
        Path etalonJsonPath = projectRoot.resolve("tmp/grid_etalon.json");
        Path outPath = projectRoot.resolve("tmp/to.docx");

        byte[] pdf = Files.readAllBytes(pdfPath);
        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);
        Files.write(outPath, generated);

        // Extract skeleton info from generated DOCX
        List<ExtractedTable> generatedTables;
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(generated))) {
            generatedTables = extractTables(docx);
        }

        // Load etalon JSON
        ObjectMapper mapper = new ObjectMapper();
        JsonNode etalonRoot = mapper.readTree(Files.readAllBytes(etalonJsonPath));
        JsonNode etalonTables = etalonRoot.get("tables");
        List<ExtractedTable> etalonTableList = new ArrayList<>();
        for (JsonNode t : etalonTables) {
            int rows = t.get("rows").asInt();
            int gridCols = t.get("gridCol_w").size();
            List<List<Integer>> rowSpans = new ArrayList<>();
            for (JsonNode rs : t.get("rowSpans")) {
                List<Integer> spans = new ArrayList<>();
                for (JsonNode s : rs) spans.add(s.asInt());
                rowSpans.add(spans);
            }
            etalonTableList.add(new ExtractedTable(gridCols, rows, rowSpans));
        }

        double gridScore = computeGridScore(generatedTables, etalonTableList);
        System.out.println("GridScore = " + String.format("%.4f", gridScore));
        System.out.println("Generated tables: " + generatedTables.size());
        for (int i = 0; i < generatedTables.size(); i++) {
            var t = generatedTables.get(i);
            System.out.println("  T" + (i + 1) + ": " + t.rowCount + " rows, "
                    + t.gridColCount + " grid cols, span patterns: " + t.rowSpans);
        }
        System.out.println("Etalon tables: " + etalonTableList.size());
        for (int i = 0; i < etalonTableList.size(); i++) {
            var t = etalonTableList.get(i);
            System.out.println("  T" + (i + 1) + ": " + t.rowCount + " rows, "
                    + t.gridColCount + " grid cols");
        }

        assertTrue(gridScore > 0.2,
                "GridScore should be > 0.2, got " + gridScore);
    }

    /** Extract table topology from a generated DOCX. */
    private List<ExtractedTable> extractTables(XWPFDocument docx) {
        List<ExtractedTable> tables = new ArrayList<>();
        for (XWPFTable tbl : docx.getTables()) {
            var ctTbl = tbl.getCTTbl();
            int gridColCount = 0;
            var tblGrid = ctTbl.getTblGrid();
            if (tblGrid != null) {
                gridColCount = tblGrid.sizeOfGridColArray();
            }
            if (gridColCount == 0 && tbl.getNumberOfRows() > 0) {
                gridColCount = tbl.getRow(0).getTableCells().size();
            }

            int rowCount = tbl.getNumberOfRows();
            List<List<Integer>> rowSpans = new ArrayList<>();
            for (int r = 0; r < rowCount; r++) {
                List<Integer> spans = new ArrayList<>();
                var row = tbl.getRow(r);
                for (int c = 0; c < row.getTableCells().size(); c++) {
                    XWPFTableCell tc = row.getCell(c);
                    int span = 1;
                    var ctTc = tc.getCTTc();
                    if (ctTc.isSetTcPr() && ctTc.getTcPr().isSetGridSpan()) {
                        span = ctTc.getTcPr().getGridSpan().getVal().intValue();
                    }
                    spans.add(span);
                }
                rowSpans.add(spans);
            }
            tables.add(new ExtractedTable(gridColCount, rowCount, rowSpans));
        }
        return tables;
    }

    /**
     * Compute GridScore:
     * 1. Greedy-align tables by (|deltaRows|, |deltaCols|)
     * 2. For each aligned pair: rowMatch = fraction of rows with exact span-pattern match
     * 3. colErr = |cols_ours - cols_et| / cols_et
     * 4. score = rowMatch * (1 - min(colErr, 1))
     * 5. GridScore = average across all etalon tables (missing → 0)
     */
    private double computeGridScore(List<ExtractedTable> generated,
                                     List<ExtractedTable> etalon) {
        if (etalon.isEmpty()) return 0.0;

        boolean[] etalonUsed = new boolean[etalon.size()];
        double totalScore = 0;

        for (ExtractedTable et : etalon) {
            // Find best matching generated table
            int bestIdx = -1;
            int bestDist = Integer.MAX_VALUE;
            for (int gi = 0; gi < generated.size(); gi++) {
                if (etalonUsed[gi]) continue;
                ExtractedTable gen = generated.get(gi);
                int dist = Math.abs(gen.rowCount - et.rowCount)
                         + Math.abs(gen.gridColCount - et.gridColCount);
                if (dist < bestDist) {
                    bestDist = dist;
                    bestIdx = gi;
                }
            }
            if (bestIdx == -1) continue;
            etalonUsed[bestIdx] = true;

            ExtractedTable gen = generated.get(bestIdx);
            double rowMatch = computeRowMatch(gen.rowSpans, et.rowSpans);
            double colErr = (double) Math.abs(gen.gridColCount - et.gridColCount) / et.gridColCount;
            double score = rowMatch * (1.0 - Math.min(colErr, 1.0));
            totalScore += score;
        }

        return totalScore / etalon.size();
    }

    /** Fraction of rows with exact span-pattern match (by index). */
    private double computeRowMatch(List<List<Integer>> genSpans,
                                    List<List<Integer>> etSpans) {
        int maxRows = Math.max(genSpans.size(), etSpans.size());
        if (maxRows == 0) return 0.0;
        int matched = 0;
        for (int i = 0; i < Math.min(genSpans.size(), etSpans.size()); i++) {
            if (genSpans.get(i).equals(etSpans.get(i))) matched++;
        }

        // Count partial matches (prefix/suffix) for diagnostic logging
        int partialMatch = 0;
        int compareRows = Math.min(genSpans.size(), etSpans.size());
        for (int i = 0; i < compareRows; i++) {
            List<Integer> gen = genSpans.get(i);
            List<Integer> et = etSpans.get(i);
            if (!gen.equals(et) && (isPrefixSuffix(gen, et) || isPrefixSuffix(et, gen))) {
                partialMatch++;
            }
        }
        if (partialMatch > 0) {
            System.out.println("  partial matches (prefix/suffix): " + partialMatch
                + "/" + compareRows);
        }

        return (double) matched / maxRows;
    }

    /** Check if shorter is a prefix or suffix of longer. */
    private boolean isPrefixSuffix(List<Integer> shorter, List<Integer> longer) {
        if (shorter.size() > longer.size()) return false;
        if (shorter.isEmpty()) return true;
        // Prefix check
        boolean isPrefix = true;
        for (int i = 0; i < shorter.size(); i++) {
            if (!shorter.get(i).equals(longer.get(i))) { isPrefix = false; break; }
        }
        if (isPrefix) return true;
        // Suffix check
        int offset = longer.size() - shorter.size();
        boolean isSuffix = true;
        for (int i = 0; i < shorter.size(); i++) {
            if (!shorter.get(i).equals(longer.get(offset + i))) { isSuffix = false; break; }
        }
        return isSuffix;
    }

    private record ExtractedTable(int gridColCount, int rowCount,
                                   List<List<Integer>> rowSpans) {}
}
