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
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;

/**
 * TextScoreTest — normalized text comparison between the generated DOCX and
 * the etalon. SequenceMatcher (faithful Java port of Python difflib, incl.
 * autojunk; verified to match difflib on identical inputs) computed on
 * whitespace-normalized text: every whitespace run (multi-space justify
 * padding, gap spacers, line breaks, tabs) collapses to a single space in
 * BOTH texts, so the metric compares content, not render artifacts.
 * Text is extracted in document order (paragraphs and tables interleaved).
 * Raw score is printed for information; the normalized score is the
 * acceptance metric (in-suite scale may differ slightly from externally
 * reported values due to extraction details, e.g. w:br line-break text).
 */
class TextScoreTest {

    /** Text-quality limit: paragraphs with an internal run of >10 spaces. */
    private static final Pattern GAP_PATTERN = Pattern.compile(" {11,}");

    @Test
    void normalizedSequenceMatcherAboveThreshold() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        Path pdfPath = projectRoot.resolve("tmp/from.pdf");
        Path etalonPath = projectRoot.resolve("tmp/etalon_to.docx");
        Path outPath = projectRoot.resolve("tmp/to.docx");

        byte[] pdf = Files.readAllBytes(pdfPath);
        byte[] etalon = Files.readAllBytes(etalonPath);

        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);
        Files.write(outPath, generated);

        String genText = extractText(generated);
        String etText = extractText(etalon);

        double rawScore = SequenceMatcher.ratio(etText, genText);
        double normScore = SequenceMatcher.ratio(normalize(etText), normalize(genText));

        System.out.println("SequenceMatcher raw  = " + String.format("%.4f", rawScore));
        System.out.println("SequenceMatcher norm = " + String.format("%.4f", normScore));

        long gapParagraphs = countGapParagraphs(generated);
        System.out.println("Paragraphs with >10-space runs = " + gapParagraphs);

        assertTrue(normScore >= 0.65,
                "Normalized SequenceMatcher should be >= 0.65, got " + String.format("%.4f", normScore));
        assertTrue(gapParagraphs <= 5,
                "Paragraphs with >10-space runs should be <= 5, got " + gapParagraphs);
    }

    @Test
    void ilvlDistributionLevel4Above20() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        byte[] pdf = Files.readAllBytes(projectRoot.resolve("tmp/from.pdf"));
        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);

        Map<Integer, Integer> ilvlDist = new HashMap<>();
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(generated))) {
            for (IBodyElement el : docx.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    var ctP = p.getCTP();
                    if (ctP.isSetPPr() && ctP.getPPr().isSetNumPr()) {
                        var numPr = ctP.getPPr().getNumPr();
                        int ilvl = numPr.isSetIlvl() ? numPr.getIlvl().getVal().intValue() : 0;
                        ilvlDist.merge(ilvl, 1, Integer::sum);
                    }
                }
            }
        }
        System.out.println("ilvl distribution: " + ilvlDist);
        int count4 = ilvlDist.getOrDefault(4, 0);
        assertTrue(count4 >= 20,
                "ilvl=4 count should be >= 20, got " + count4);
    }

    @Test
    void ilvlDistributionAcceptanceCriteria() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        byte[] pdf = Files.readAllBytes(projectRoot.resolve("tmp/from.pdf"));
        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);

        int numPrCount = 0;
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
        }
        System.out.println("numPr count: " + numPrCount);
        System.out.println("ilvl distribution: " + ilvlDist);

        assertTrue(numPrCount >= 250 && numPrCount <= 260,
                "numPr count should be in [250, 260], got " + numPrCount);
        int count0 = ilvlDist.getOrDefault(0, 0);
        assertTrue(count0 <= 130,
                "ilvl=0 count should be <= 130, got " + count0);
        int count1 = ilvlDist.getOrDefault(1, 0);
        assertTrue(Math.abs(count1 - 50) <= 25,
                "ilvl=1 count should be within 25 of 50, got " + count1);
        int count3 = ilvlDist.getOrDefault(3, 0);
        assertTrue(count3 >= 10,
                "ilvl=3 count should be >= 10, got " + count3);
    }

    @Test
    void tableNumPrAndLiteralsAcceptance() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        byte[] pdf = Files.readAllBytes(projectRoot.resolve("tmp/from.pdf"));
        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);

        int tableNumPr = 0;
        int literalMarkers = 0;
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(generated))) {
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
                                    String trimmed = text.stripLeading();
                                    if (trimmed.startsWith("\u2022")
                                            || trimmed.startsWith("<")
                                            || trimmed.startsWith("\u00AB")
                                            || trimmed.startsWith("V")
                                            || trimmed.startsWith("\u25A0")
                                            || trimmed.startsWith("\u2023")
                                            || trimmed.startsWith("\u00B7")
                                            || trimmed.startsWith("\u25CB")) {
                                        literalMarkers++;
                                    }
                                    // Also catch markers in the MIDDLE of cell text
                                    else if (text.contains("\u2022")
                                            || text.contains("\u00AB")
                                            || text.contains("\u25A0")
                                            || text.contains("\u2023")
                                            || text.contains("\u00B7")
                                            || text.contains("\u25CB")) {
                                        literalMarkers++;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        System.out.println("Table numPr count = " + tableNumPr);
        System.out.println("Literal markers in cells = " + literalMarkers);

        assertTrue(tableNumPr >= 20,
                "Table numPr count should be >= 20, got " + tableNumPr);
        assertTrue(literalMarkers == 0,
                "Literal markers in cells should be 0, got " + literalMarkers);
    }

    /** Count body and table-cell paragraphs containing a run of >10 spaces. */
    private long countGapParagraphs(byte[] docxBytes) throws Exception {
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            long count = 0;
            for (IBodyElement el : docx.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    if (GAP_PATTERN.matcher(p.getText()).find()) count++;
                } else if (el instanceof XWPFTable t) {
                    for (XWPFTableRow row : t.getRows()) {
                        for (XWPFTableCell cell : row.getTableCells()) {
                            for (XWPFParagraph p : cell.getParagraphs()) {
                                if (GAP_PATTERN.matcher(p.getText()).find()) count++;
                            }
                        }
                    }
                }
            }
            return count;
        }
    }

    /** Extract full text in document order (paragraphs and tables interleaved). */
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

    /** Collapse every whitespace run (>= 2 spaces, newlines) to a single space. */
    private String normalize(String text) {
        return text.replaceAll("\\s+", " ").trim();
    }

    /**
     * Java port of Python difflib.SequenceMatcher.ratio(): recursive
     * longest-matching-block decomposition with the autojunk heuristic —
     * for len(b) >= 200, characters more frequent than len(b)/100+1 are
     * purged from the matching index (so spaces do not form matches on
     * their own). ratio = 2M / (len(a) + len(b)), M = matched length.
     */
    static final class SequenceMatcher {

        static double ratio(String a, String b) {
            if (a.isEmpty() && b.isEmpty()) return 1.0;
            if (a.isEmpty() || b.isEmpty()) return 0.0;

            Map<Character, List<Integer>> b2j = new HashMap<>();
            Map<Character, Integer> counts = new HashMap<>();
            for (int j = 0; j < b.length(); j++) {
                char c = b.charAt(j);
                b2j.computeIfAbsent(c, k -> new ArrayList<>()).add(j);
                counts.merge(c, 1, Integer::sum);
            }
            // autojunk: purge popular elements (appearing more than len(b)/100 + 1 times)
            if (b.length() >= 200) {
                int ntest = b.length() / 100 + 1;
                b2j.values().removeIf(indices -> indices.size() > ntest);
            }

            List<int[]> blocks = new ArrayList<>();
            Deque<int[]> queue = new ArrayDeque<>();
            queue.push(new int[]{0, a.length(), 0, b.length()});
            while (!queue.isEmpty()) {
                int[] q = queue.pop();
                int alo = q[0], ahi = q[1], blo = q[2], bhi = q[3];
                int[] m = findLongestMatch(a, b, b2j, alo, ahi, blo, bhi);
                if (m[2] != 0) {
                    blocks.add(m);
                    if (alo < m[0] && blo < m[1]) {
                        queue.push(new int[]{alo, m[0], blo, m[1]});
                    }
                    if (m[0] + m[2] < ahi && m[1] + m[2] < bhi) {
                        queue.push(new int[]{m[0] + m[2], ahi, m[1] + m[2], bhi});
                    }
                }
            }
            blocks.sort(Comparator.comparingInt(m -> m[0]));

            long matched = 0;
            for (int[] m : blocks) {
                matched += m[2];
            }
            return 2.0 * matched / (a.length() + b.length());
        }

        /** Longest matching block in a[alo..ahi) vs b[blo..bhi): {i, j, size}. */
        private static int[] findLongestMatch(String a, String b,
                                               Map<Character, List<Integer>> b2j,
                                               int alo, int ahi, int blo, int bhi) {
            int besti = alo, bestj = blo, bestsize = 0;
            Map<Integer, Integer> j2len = new HashMap<>();
            for (int i = alo; i < ahi; i++) {
                Map<Integer, Integer> newj2len = new HashMap<>();
                List<Integer> js = b2j.get(a.charAt(i));
                if (js != null) {
                    for (int j : js) {
                        if (j < blo) continue;
                        if (j >= bhi) break;
                        int k = j2len.getOrDefault(j - 1, 0) + 1;
                        newj2len.put(j, k);
                        if (k > bestsize) {
                            besti = i - k + 1;
                            bestj = j - k + 1;
                            bestsize = k;
                        }
                    }
                }
                j2len = newj2len;
            }
            // Extend the match at each end over matching characters
            // (difflib: extend over non-junk; junk set is empty with autojunk)
            while (besti > alo && bestj > blo
                    && a.charAt(besti - 1) == b.charAt(bestj - 1)) {
                besti--;
                bestj--;
                bestsize++;
            }
            while (besti + bestsize < ahi && bestj + bestsize < bhi
                    && a.charAt(besti + bestsize) == b.charAt(bestj + bestsize)) {
                bestsize++;
            }
            return new int[]{besti, bestj, bestsize};
        }
    }
}
