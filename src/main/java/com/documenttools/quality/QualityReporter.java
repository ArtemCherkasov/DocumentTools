package com.documenttools.quality;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * QualityReporter — compares a generated DOCX against an etalon DOCX and the
 * source PDF, producing a QualityReport with structural metrics.
 */
public class QualityReporter {

    public QualityReport compare(byte[] generatedDocx, byte[] etalonDocx, byte[] sourcePdf) throws IOException {
        DocxMetrics gen = parseDocxMetrics(generatedDocx);
        DocxMetrics etalon = parseDocxMetrics(etalonDocx);

        // Word coverage: PDF words found in generated DOCX (multiset)
        List<String> pdfWords = extractPdfWords(sourcePdf);
        List<String> docxWords = extractDocxWords(generatedDocx);
        int wordCoverage = computeWordCoverage(pdfWords, docxWords);

        // Order similarity: LCS-based ratio between generated and etalon DOCX
        List<String> etalonWords = extractDocxWords(etalonDocx);
        double orderSim = computeOrderSimilarity(docxWords, etalonWords);

        return new QualityReport(
                wordCoverage,
                gen.paragraphCount, etalon.paragraphCount,
                gen.tableCount, etalon.tableCount,
                gen.tableRowCount, etalon.tableRowCount,
                gen.tableCellCount, etalon.tableCellCount,
                gen.sectionCount, etalon.sectionCount,
                gen.headerFooterPartCount, etalon.headerFooterPartCount,
                gen.hyperlinkCount, etalon.hyperlinkCount,
                gen.drawingCount, etalon.drawingCount,
                gen.literalBulletCount,
                gen.literalLtCount,
                gen.rawFontNames,
                orderSim
        );
    }

    // ---- DOCX metrics ----

    private record DocxMetrics(
            int paragraphCount,
            int tableCount,
            int tableRowCount,
            int tableCellCount,
            int sectionCount,
            int headerFooterPartCount,
            int hyperlinkCount,
            int drawingCount,
            int literalBulletCount,
            int literalLtCount,
            List<String> rawFontNames
    ) {}

    private DocxMetrics parseDocxMetrics(byte[] docxBytes) throws IOException {
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            int paragraphCount = docx.getParagraphs().size();
            int literalBullet = 0;
            int literalLt = 0;
            Set<String> fontNames = new HashSet<>();

            for (XWPFParagraph p : docx.getParagraphs()) {
                for (XWPFRun r : p.getRuns()) {
                    String text = r.getText(0);
                    if (text == null) continue;
                    for (char c : text.toCharArray()) {
                        if (c == '\u2022') literalBullet++;
                        if (c == '<') literalLt++;
                    }
                    String font = r.getFontFamily();
                    if (font != null) fontNames.add(font);
                }
            }

            // Tables
            List<XWPFTable> tables = docx.getTables();
            int tableCount = tables.size();
            int tableRows = 0;
            int tableCells = 0;
            for (XWPFTable t : tables) {
                tableRows += t.getNumberOfRows();
                for (int r = 0; r < t.getNumberOfRows(); r++) {
                    tableCells += t.getRow(r).getTableCells().size();
                }
            }

            // Sections: count sectPr in body + per-paragraph sectPr
            int sections = 0;
            CTSectPr bodySectPr = docx.getDocument().getBody().getSectPr();
            if (bodySectPr != null) sections++;
            for (XWPFParagraph p : docx.getParagraphs()) {
                CTP ctP = p.getCTP();
                if (ctP.isSetPPr() && ctP.getPPr().isSetSectPr()) {
                    sections++;
                }
            }

            // Header/footer parts
            int headerFooterParts = 0;
            try { headerFooterParts += docx.getHeaderList().size(); } catch (Exception ignored) {}
            try { headerFooterParts += docx.getFooterList().size(); } catch (Exception ignored) {}

            // Hyperlinks: scan XML for w:hyperlink elements
            int hyperlinks = countXmlElements(docx, "hyperlink");

            // Drawings: scan XML for w:drawing elements
            int drawings = countXmlElements(docx, "drawing");

            // Raw font names (EX_CFF_*)
            List<String> rawFonts = new ArrayList<>();
            for (String f : fontNames) {
                if (f.contains("EX_CFF_")) rawFonts.add(f);
            }
            Collections.sort(rawFonts);

            return new DocxMetrics(
                    paragraphCount, tableCount, tableRows, tableCells,
                    sections, headerFooterParts, hyperlinks, drawings,
                    literalBullet, literalLt, rawFonts
            );
        }
    }

    private int countXmlElements(XWPFDocument docx, String localName) {
        int count = 0;
        // Count in body paragraphs
        for (XWPFParagraph p : docx.getParagraphs()) {
            count += countInXml(p.getCTP().toString(), localName);
        }
        // Count in tables
        for (XWPFTable t : docx.getTables()) {
            for (int r = 0; r < t.getNumberOfRows(); r++) {
                for (XWPFTableCell c : t.getRow(r).getTableCells()) {
                    for (XWPFParagraph p : c.getParagraphs()) {
                        count += countInXml(p.getCTP().toString(), localName);
                    }
                }
            }
        }
        // Count in headers/footers
        try {
            for (var h : docx.getHeaderList()) {
                for (XWPFParagraph p : h.getParagraphs()) {
                    count += countInXml(p.getCTP().toString(), localName);
                }
            }
        } catch (Exception ignored) {}
        try {
            for (var f : docx.getFooterList()) {
                for (XWPFParagraph p : f.getParagraphs()) {
                    count += countInXml(p.getCTP().toString(), localName);
                }
            }
        } catch (Exception ignored) {}
        return count;
    }

    private int countInXml(String xml, String localName) {
        int count = 0;
        int idx = 0;
        String tag1 = "<w:" + localName;
        String tag2 = "<w:" + localName + " ";
        while (true) {
            int p1 = xml.indexOf(tag1, idx);
            int p2 = xml.indexOf(tag2, idx);
            int pos = -1;
            if (p1 >= 0 && p2 >= 0) pos = Math.min(p1, p2);
            else if (p1 >= 0) pos = p1;
            else if (p2 >= 0) pos = p2;
            if (pos < 0) break;
            count++;
            idx = pos + 1;
        }
        return count;
    }

    // ---- Word coverage ----

    private List<String> extractPdfWords(byte[] pdfBytes) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(pdf);
            return tokenize(text);
        }
    }

    private List<String> extractDocxWords(byte[] docxBytes) throws IOException {
        try (XWPFDocument docx = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            StringBuilder sb = new StringBuilder();
            for (XWPFParagraph p : docx.getParagraphs()) {
                sb.append(p.getText()).append(' ');
            }
            for (XWPFTable t : docx.getTables()) {
                for (int r = 0; r < t.getNumberOfRows(); r++) {
                    for (XWPFTableCell c : t.getRow(r).getTableCells()) {
                        for (XWPFParagraph p : c.getParagraphs()) {
                            sb.append(p.getText()).append(' ');
                        }
                    }
                }
            }
            return tokenize(sb.toString());
        }
    }

    private List<String> tokenize(String text) {
        List<String> words = new ArrayList<>();
        String[] tokens = text.split("[\\s\\p{Punct}]+");
        for (String t : tokens) {
            if (!t.isEmpty()) words.add(t.toLowerCase());
        }
        return words;
    }

    private int computeWordCoverage(List<String> pdfWords, List<String> docxWords) {
        if (pdfWords.isEmpty()) return 100;
        Map<String, Integer> docxMultiset = new HashMap<>();
        for (String w : docxWords) docxMultiset.merge(w, 1, Integer::sum);

        int matched = 0;
        Map<String, Integer> remaining = new HashMap<>(docxMultiset);
        for (String w : pdfWords) {
            Integer cnt = remaining.get(w);
            if (cnt != null && cnt > 0) {
                matched++;
                remaining.put(w, cnt - 1);
            }
        }
        return (int) Math.round(100.0 * matched / pdfWords.size());
    }

    // ---- Order similarity (LCS-based) ----

    private double computeOrderSimilarity(List<String> genWords, List<String> etalonWords) {
        if (genWords.isEmpty() || etalonWords.isEmpty()) return 0.0;
        // Compare up to 2000 words from each via LCS ratio
        int limit = Math.min(Math.min(genWords.size(), etalonWords.size()), 2000);
        List<String> gen = genWords.subList(0, limit);
        List<String> etalon = etalonWords.subList(0, limit);
        double lcs = longestCommonSubsequence(gen, etalon);
        return lcs / limit;
    }

    private int longestCommonSubsequence(List<String> a, List<String> b) {
        int n = a.size();
        int m = b.size();
        // Use space-optimized LCS (two rows)
        int[] prev = new int[m + 1];
        int[] curr = new int[m + 1];
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                if (a.get(i - 1).equals(b.get(j - 1))) {
                    curr[j] = prev[j - 1] + 1;
                } else {
                    curr[j] = Math.max(prev[j], curr[j - 1]);
                }
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[m];
    }
}
