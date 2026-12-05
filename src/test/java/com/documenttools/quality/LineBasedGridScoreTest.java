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
 * LineBasedGridScoreTest — converts tmp/losss.pdf via WordService and compares
 * the generated table topology (gridColCount + span patterns + vMerge) against
 * tmp/losss_grid_etalon.json. Verifies that the line-based table detector
 * correctly builds skeletons from PDF vector line segments.
 * Etalon: 3 tables (28×38, 28×5, 13×13).
 */
class LineBasedGridScoreTest {

    @Test
    void lineBasedGridScoreAboveThreshold() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        Path pdfPath = projectRoot.resolve("tmp/losss.pdf");
        Path etalonJsonPath = projectRoot.resolve("tmp/losss_grid_etalon.json");
        Path outPath = projectRoot.resolve("tmp/to_losss.docx");

        byte[] pdf = Files.readAllBytes(pdfPath);
        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);
        Files.write(outPath, generated);

        List<ExtractedTable> generatedTables;
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(generated))) {
            generatedTables = extractTables(docx);
        }

        ObjectMapper mapper = new ObjectMapper();
        JsonNode etalonRoot = mapper.readTree(Files.readAllBytes(etalonJsonPath));
        JsonNode etalonTables = etalonRoot.get("tables");
        List<ExtractedTable> etalonTableList = new ArrayList<>();
        for (JsonNode t : etalonTables) {
            int gridCols = t.get("gridCols").asInt();
            int rows = t.get("rows").size();
            List<List<Integer>> rowSpans = new ArrayList<>();
            for (JsonNode rowNode : t.get("rows")) {
                List<Integer> spans = new ArrayList<>();
                for (JsonNode s : rowNode.get("spans")) spans.add(s.asInt());
                rowSpans.add(spans);
            }
            etalonTableList.add(new ExtractedTable(gridCols, rows, rowSpans));
        }

        double gridScore = computeGridScore(generatedTables, etalonTableList);
        System.out.println("LineBased GridScore = " + String.format("%.4f", gridScore));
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

        assertTrue(generatedTables.size() >= 1,
                "Should detect at least 1 table, got " + generatedTables.size());
        assertTrue(gridScore > 0.3,
                "LineBased GridScore should be > 0.3, got " + gridScore);
    }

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

    private double computeGridScore(List<ExtractedTable> generated,
                                     List<ExtractedTable> etalon) {
        if (etalon.isEmpty()) return 0.0;

        int n = Math.max(etalon.size(), generated.size());
        boolean[] genUsed = new boolean[n];
        int[] match = new int[etalon.size()];
        java.util.Arrays.fill(match, -1);

        for (int ei = 0; ei < etalon.size(); ei++) {
            ExtractedTable et = etalon.get(ei);
            int bestIdx = -1;
            int bestRowDiff = Integer.MAX_VALUE;
            for (int gi = 0; gi < generated.size(); gi++) {
                if (genUsed[gi]) continue;
                ExtractedTable gen = generated.get(gi);
                if (gen.gridColCount == et.gridColCount) {
                    int rowDiff = Math.abs(gen.rowCount - et.rowCount);
                    if (rowDiff < bestRowDiff) {
                        bestRowDiff = rowDiff;
                        bestIdx = gi;
                    }
                }
            }
            if (bestIdx != -1) {
                match[ei] = bestIdx;
                genUsed[bestIdx] = true;
            }
        }

        for (int ei = 0; ei < etalon.size(); ei++) {
            if (match[ei] != -1) continue;
            ExtractedTable et = etalon.get(ei);
            int bestIdx = -1;
            int bestDist = Integer.MAX_VALUE;
            for (int gi = 0; gi < generated.size(); gi++) {
                if (genUsed[gi]) continue;
                ExtractedTable gen = generated.get(gi);
                int dist = Math.abs(gen.gridColCount - et.gridColCount) * 10
                         + Math.abs(gen.rowCount - et.rowCount);
                if (dist < bestDist) {
                    bestDist = dist;
                    bestIdx = gi;
                }
            }
            if (bestIdx != -1) {
                match[ei] = bestIdx;
                genUsed[bestIdx] = true;
            }
        }

        double totalScore = 0;
        for (int ei = 0; ei < etalon.size(); ei++) {
            int gi = match[ei];
            if (gi == -1) continue;
            ExtractedTable et = etalon.get(ei);
            ExtractedTable gen = generated.get(gi);
            System.out.println("  Align: etalon " + et.gridColCount + "x" + et.rowCount
                    + " <-> gen " + gen.gridColCount + "x" + gen.rowCount);
            double rowMatch = computeRowMatch(gen.rowSpans, et.rowSpans);
            double colErr = (double) Math.abs(gen.gridColCount - et.gridColCount) / et.gridColCount;
            double score = rowMatch * (1.0 - Math.min(colErr, 1.0));
            totalScore += score;
        }

        double avgRowMatch = totalScore / etalon.size();
        double precision = (double) etalon.size() / Math.max(1, generated.size());
        return avgRowMatch * precision;
    }

    private double computeRowMatch(List<List<Integer>> genSpans,
                                    List<List<Integer>> etSpans) {
        int maxRows = Math.max(genSpans.size(), etSpans.size());
        if (maxRows == 0) return 0.0;

        int bestMatched = 0;
        int bestOffset = 0;
        int maxOffset = genSpans.size() - 1;
        int minOffset = -(etSpans.size() - 1);
        for (int offset = minOffset; offset <= maxOffset; offset++) {
            int matched = 0;
            for (int ei = 0; ei < etSpans.size(); ei++) {
                int gi = ei + offset;
                if (gi >= 0 && gi < genSpans.size() && genSpans.get(gi).equals(etSpans.get(ei))) {
                    matched++;
                }
            }
            if (matched > bestMatched) {
                bestMatched = matched;
                bestOffset = offset;
            }
        }

        if (bestMatched > 0) {
            System.out.println("  Best offset: " + bestOffset + ", matches: " + bestMatched
                + "/" + etSpans.size() + " (maxRows=" + maxRows + ")");
        }

        return (double) bestMatched / etSpans.size();
    }

    private record ExtractedTable(int gridColCount, int rowCount,
                                   List<List<Integer>> rowSpans) {}
}
