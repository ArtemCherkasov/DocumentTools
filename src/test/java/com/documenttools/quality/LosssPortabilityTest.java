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

        // numPr / ilvl distribution
        int numPrCount = 0;
        int tableNumPr = 0;
        int literalMarkers = 0;
        Map<Integer, Integer> ilvlDist = new HashMap<>();
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(generated))) {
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
        }
        System.out.println("numPr count: " + numPrCount);
        System.out.println("ilvl distribution: " + ilvlDist);
        System.out.println("Table numPr count = " + tableNumPr);
        System.out.println("Literal markers in cells = " + literalMarkers);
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
