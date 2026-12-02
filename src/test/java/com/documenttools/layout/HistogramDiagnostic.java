package com.documenttools.layout;

import com.documenttools.service.pdf.WordExtractor;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.Word;
import com.documenttools.service.pdf.layout.PageMarginsDetector;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * HistogramDiagnostic — dumps the X-coverage histogram for a page
 * to understand why column detection fails.
 */
class HistogramDiagnostic {

    @Test
    void dumpHistogramPage5() throws Exception {
        Path pdfPath = Path.of("").toAbsolutePath().resolve("tmp/from.pdf");
        byte[] pdfBytes = Files.readAllBytes(pdfPath);

        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            WordExtractor extractor = new WordExtractor();
            List<Word> allWords = extractor.extractAllWords(pdf);

            PDRectangle mediaBox = pdf.getPage(0).getMediaBox();
            PageMarginsDetector md = new PageMarginsDetector();
            PageMargins margins = md.detect(allWords, mediaBox.getWidth(), mediaBox.getHeight());

            int pageIdx = 4; // page 5 (0-based)
            List<Word> pageWords = allWords.stream()
                    .filter(w -> w.pageIndex() == pageIdx)
                    .toList();

            // Build histogram with 5pt bins
            float binSize = 5.0f;
            float x0 = margins.left();
            float x1 = margins.right();
            int numBins = (int) ((x1 - x0) / binSize) + 1;
            int[] binCount = new int[numBins];

            for (Word w : pageWords) {
                int startBin = Math.max(0, (int) ((w.x() - x0) / binSize));
                int endBin = Math.min(numBins - 1, (int) ((w.x() + w.width() - x0) / binSize));
                for (int b = startBin; b <= endBin; b++) binCount[b]++;
            }

            int maxCount = 0;
            for (int c : binCount) if (c > maxCount) maxCount = c;

            System.out.println("Page 5 histogram (binSize=" + binSize + "pt, maxCount=" + maxCount + "):");
            for (int b = 0; b < numBins; b++) {
                float binX = x0 + b * binSize;
                int pct = maxCount > 0 ? (binCount[b] * 100 / maxCount) : 0;
                String bar = "#".repeat(pct / 2);
                System.out.printf("  X=%5.1f count=%3d (%2d%%) %s%n", binX, binCount[b], pct, bar);
            }

            // Also show Y bands of words at different X ranges
            System.out.println("\nWord X distribution:");
            int numRanges = 10;
            float rangeWidth = (x1 - x0) / numRanges;
            for (int r = 0; r < numRanges; r++) {
                float rx0 = x0 + r * rangeWidth;
                float rx1 = rx0 + rangeWidth;
                long count = pageWords.stream()
                        .filter(w -> w.x() >= rx0 && w.x() < rx1)
                        .count();
                System.out.printf("  X[%5.1f-%5.1f]: %d words%n", rx0, rx1, count);
            }
        }
    }
}
