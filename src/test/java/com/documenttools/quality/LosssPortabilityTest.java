package com.documenttools.quality;

import com.documenttools.service.WordService;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LosssPortabilityTest — converts tmp/losss.pdf via WordService and compares
 * the output against tmp/losss_etalon.docx. Reports QualityReporter metrics,
 * SequenceMatcher, numPr/ilvl distribution, and literal markers.
 * Portability check: how well heuristics tuned on from.pdf transfer to
 * another document of the same class. No fixes — just measure.
 */
class LosssPortabilityTest {

    @Test
    void convertAndCompare() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        Path pdfPath = projectRoot.resolve("tmp/losss.pdf");
        Path etalonPath = projectRoot.resolve("tmp/losss_etalon.docx");
        Path outPath = projectRoot.resolve("tmp/to_losss.docx");

        byte[] pdf = Files.readAllBytes(pdfPath);
        byte[] etalon = Files.readAllBytes(etalonPath);

        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);
        Files.write(outPath, generated);

        // QualityReporter
        QualityReporter reporter = new QualityReporter();
        QualityReport report = reporter.compare(generated, etalon, pdf);
        System.out.println(report);
        assertNotNull(report, "Quality report should not be null");

        // SequenceMatcher
        String genText = extractText(generated);
        String etText = extractText(etalon);
        double rawScore = TextScoreTest.SequenceMatcher.ratio(etText, genText);
        double normScore = TextScoreTest.SequenceMatcher.ratio(
                normalize(etText), normalize(genText));
        System.out.println("SequenceMatcher raw  = " + String.format("%.4f", rawScore));
        System.out.println("SequenceMatcher norm = " + String.format("%.4f", normScore));

        // numPr / ilvl distribution + vMerge analysis
        int numPrCount = 0;
        int tableNumPr = 0;
        int literalMarkers = 0;
        int vmT1Count = 0;
        int t2Rows = 0;
        int t2Cols = 0;
        int t2VmCount = 0;
        Map<Integer, Integer> ilvlDist = new HashMap<>();
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(generated))) {
            List<XWPFTable> tables = docx.getTables();
            for (IBodyElement el : docx.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    var ctP = p.getCTP();
                    if (ctP.isSetPPr() && ctP.getPPr().isSetNumPr()) {
                        numPrCount++;
                        var numPr = ctP.getPPr().getNumPr();
                        int ilvl = numPr.isSetIlvl() ? numPr.getIlvl().getVal().intValue() : 0;
                        ilvlDist.merge(ilvl, 1, Integer::sum);
                    }
                }
            }
            // Table numPr + literal markers
            for (XWPFTable t : docx.getTables()) {
                for (XWPFTableRow row : t.getRows()) {
                    for (XWPFTableCell cell : row.getTableCells()) {
                        for (XWPFParagraph p : cell.getParagraphs()) {
                            var ctP = p.getCTP();
                            if (ctP.isSetPPr() && ctP.getPPr().isSetNumPr()) {
                                tableNumPr++;
                            } else {
                                String text = p.getText();
                                if (text != null && !text.isEmpty()) {
                                    if (text.contains("\u2022") || text.contains("\u00AB")
                                            || text.contains("\u25A0") || text.contains("\u2023")
                                            || text.contains("\u00B7") || text.contains("\u25CB")
                                            || text.contains("<")) {
                                        literalMarkers++;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // vMerge analysis per table
            for (XWPFTable t : tables) {
                int gridCols = 0;
                int vmCount = 0;
                var ctTbl = t.getCTTbl();
                if (ctTbl.getTblGrid() != null) {
                    gridCols = ctTbl.getTblGrid().getGridColList().size();
                }
                if (gridCols == 0) {
                    for (XWPFTableRow row : t.getRows()) {
                        gridCols = Math.max(gridCols, row.getTableCells().size());
                    }
                }
                for (XWPFTableRow row : t.getRows()) {
                    for (XWPFTableCell cell : row.getTableCells()) {
                        var ctTc = cell.getCTTc();
                        if (ctTc.isSetTcPr() && ctTc.getTcPr().isSetVMerge()) {
                            vmCount++;
                        }
                    }
                }
                if (gridCols > 15 && vmT1Count == 0) {
                    vmT1Count = vmCount;
                } else if (gridCols <= 15 && t2Rows == 0) {
                    t2Rows = t.getRows().size();
                    t2Cols = gridCols;
                    t2VmCount = vmCount;
                }
            }
        }
        System.out.println("numPr count: " + numPrCount);
        System.out.println("ilvl distribution: " + ilvlDist);
        System.out.println("Table numPr count = " + tableNumPr);
        System.out.println("Literal markers in cells = " + literalMarkers);
        System.out.println("vm T1 count = " + vmT1Count);
        System.out.println("T2: rows=" + t2Rows + ", cols=" + t2Cols + ", vm=" + t2VmCount);

        // Acceptance thresholds
        assertTrue(normScore >= 0.50,
                "SequenceMatcher norm should be >= 0.50, got " + String.format("%.4f", normScore));
        assertTrue(vmT1Count >= 700 && vmT1Count <= 800,
                "vm T1 count should be in [700, 800], got " + vmT1Count);
        assertTrue(t2Rows == 13 && t2Cols == 13,
                "T2 should be 13x13, got " + t2Rows + "x" + t2Cols);
        assertTrue(t2VmCount == 0,
                "T2 vm should be 0, got " + t2VmCount);
    }

    private String extractText(byte[] docxBytes) throws Exception {
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            StringBuilder sb = new StringBuilder();
            for (IBodyElement el : docx.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    sb.append(p.getText()).append('\n');
                } else if (el instanceof XWPFTable t) {
                    for (XWPFTableRow row : t.getRows()) {
                        for (XWPFTableCell cell : row.getTableCells()) {
                            for (XWPFParagraph p : cell.getParagraphs()) {
                                sb.append(p.getText()).append('\n');
                            }
                        }
                    }
                    sb.append('\n');
                }
            }
            return sb.toString();
        }
    }

    private String normalize(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }
}
