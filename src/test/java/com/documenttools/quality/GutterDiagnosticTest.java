package com.documenttools.quality;

import com.documenttools.service.pdf.WordExtractor;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.Word;
import com.documenttools.service.pdf.layout.ColumnDetector;
import com.documenttools.service.pdf.layout.LineBuilder;
import com.documenttools.service.pdf.layout.PageMarginsDetector;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** TEMPORARY diagnostic: gap-channel analysis for two-column text pages. */
@Disabled
class GutterDiagnosticTest {

    @Test
    void dumpGutterHistogram() throws Exception {
        Path pdfPath = Path.of("").toAbsolutePath().resolve("tmp/from.pdf");
        byte[] pdfBytes = Files.readAllBytes(pdfPath);
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            WordExtractor extractor = new WordExtractor();
            List<Word> allWords = extractor.extractAllWords(pdf);
            PDRectangle mediaBox = pdf.getPage(0).getMediaBox();
            float pageWidth = mediaBox.getWidth();
            float pageHeight = mediaBox.getHeight();
            PageMargins margins = new PageMarginsDetector().detect(allWords, pageWidth, pageHeight);

            for (int pageIdx = 0; pageIdx < pdf.getNumberOfPages(); pageIdx++) {
                final int pi = pageIdx;
                List<Word> pageWords = allWords.stream()
                        .filter(w -> w.pageIndex() == pi)
                        .filter(w -> w.y() > 21.5f && w.y() < pageHeight - 19.0f)
                        .toList();
                ColumnRegion contentRegion = new ColumnRegion(
                        margins.left(), margins.right(), margins.top(), pageHeight);
                ColumnDetector cd = new ColumnDetector();
                List<ColumnRegion> columns = cd.detectColumns(pageWords, contentRegion);
                LineBuilder lb = new LineBuilder();

                for (ColumnRegion col : columns) {
                    List<StyledLine> lines = lb.buildLines(pageWords, col);
                    boolean hasV = lines.stream().anyMatch(l -> lineText(l).contains("Выдержка")
                            || lineText(l).contains("Пожар") || lineText(l).contains("Залив"));
                    if (!hasV) continue;

                    System.out.println("=== page " + (pageIdx + 1) + " region x0=" + col.x0()
                            + " x1=" + col.x1() + " lines=" + lines.size());
                    // gap histogram: position -> count, for gaps >= 3pt
                    Map<Integer, Integer> hist = new TreeMap<>();
                    Map<Integer, Float> binX = new HashMap<>();
                    for (StyledLine l : lines) {
                        List<StyledFragment> frags = l.fragments();
                        for (int k = 1; k < frags.size(); k++) {
                            float prevEnd = frags.get(k - 1).x() + frags.get(k - 1).width();
                            float gap = frags.get(k).x() - prevEnd;
                            if (gap >= 3.0f) {
                                int bin = Math.round(frags.get(k).x() / 2.5f);
                                hist.merge(bin, 1, Integer::sum);
                                binX.put(bin, frags.get(k).x());
                            }
                        }
                    }
                    for (var e : hist.entrySet()) {
                        if (e.getValue() >= 3) {
                            System.out.println("  gapBin x=" + binX.get(e.getKey())
                                    + " count=" + e.getValue());
                        }
                    }
                    // dump top-60 gaps by frequency: absolute X of right fragment
                    for (var e : hist.entrySet()) {
                        if (e.getValue() >= 8) {
                            System.out.println("  STRONG bin x=" + binX.get(e.getKey())
                                    + " count=" + e.getValue()
                                    + " of " + lines.size() + " lines");
                        }
                    }
                    // dump first 40 lines: fragments with gaps
                    for (int i = 0; i < Math.min(60, lines.size()); i++) {
                        StyledLine l = lines.get(i);
                        StringBuilder sb = new StringBuilder();
                        List<StyledFragment> frags = l.fragments();
                        for (int k = 0; k < frags.size(); k++) {
                            if (k > 0) {
                                float prevEnd = frags.get(k - 1).x() + frags.get(k - 1).width();
                                sb.append(String.format(" <%.1f> ", frags.get(k).x() - prevEnd));
                            }
                            String t = frags.get(k).text();
                            sb.append(t, 0, Math.min(12, t.length()));
                        }
                        String s = sb.toString();
                        System.out.println("  L" + i + " y=" + l.y() + " nfr=" + frags.size()
                                + " | " + (s.length() > 130 ? s.substring(0, 130) : s));
                    }
                }
            }
        }
    }

    private String lineText(StyledLine l) {
        StringBuilder sb = new StringBuilder();
        for (StyledFragment f : l.fragments()) sb.append(f.text());
        return sb.toString();
    }
}
