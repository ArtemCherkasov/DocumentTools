package com.documenttools.layout;

import com.documenttools.service.pdf.WordExtractor;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.Word;
import com.documenttools.service.pdf.layout.ColumnDetector;
import com.documenttools.service.pdf.layout.LineBuilder;
import com.documenttools.service.pdf.layout.PageMarginsDetector;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * ColumnDetectionMicroExperiment — diagnostic test that prints detected
 * columns and their text on page 2 to verify reading order.
 */
class ColumnDetectionMicroExperiment {

    @Test
    void detectColumnsOnPage2() throws Exception {
        Path pdfPath = Path.of("").toAbsolutePath().resolve("tmp/from.pdf");
        byte[] pdfBytes = Files.readAllBytes(pdfPath);

        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            WordExtractor extractor = new WordExtractor();
            List<Word> allWords = extractor.extractAllWords(pdf);

            PDRectangle mediaBox = pdf.getPage(0).getMediaBox();
            float pageWidth = mediaBox.getWidth();
            float pageHeight = mediaBox.getHeight();

            PageMarginsDetector md = new PageMarginsDetector();
            PageMargins margins = md.detect(allWords, pageWidth, pageHeight);
            System.out.println("Page size: " + pageWidth + " x " + pageHeight);
            System.out.println("Margins: " + margins);

            // Analyze page 2 (index 1)
            int pageIdx = 1;
            List<Word> pageWords = allWords.stream()
                    .filter(w -> w.pageIndex() == pageIdx)
                    .toList();
            System.out.println("Words on page " + (pageIdx + 1) + ": " + pageWords.size());

            // Print Y range
            float minY = pageWords.stream().map(Word::y).min(Float::compare).orElse(0f);
            float maxY = pageWords.stream().map(Word::y).max(Float::compare).orElse(0f);
            System.out.println("Y range: " + minY + " to " + maxY);

            // Detect columns
            ColumnDetector cd = new ColumnDetector();
            ColumnRegion contentRegion = new ColumnRegion(margins.left(), margins.right(), margins.top(), pageHeight);
            System.out.println("Content region: " + contentRegion);
            List<ColumnRegion> columns = cd.detectColumns(pageWords, contentRegion);
            System.out.println("Detected " + columns.size() + " column(s):");
            for (int i = 0; i < columns.size(); i++) {
                System.out.println("  Col " + i + ": " + columns.get(i) + " (width=" + columns.get(i).width() + ")");
            }

            // Print text per column
            LineBuilder lb = new LineBuilder();
            for (int i = 0; i < columns.size(); i++) {
                System.out.println("\n=== Column " + i + " text (first 15 lines) ===");
                List<StyledLine> lines = lb.buildLines(pageWords, columns.get(i));
                for (int j = 0; j < Math.min(15, lines.size()); j++) {
                    StyledLine line = lines.get(j);
                    StringBuilder sb = new StringBuilder();
                    for (var f : line.fragments()) sb.append(f.text());
                    System.out.println("  L" + j + " [y=" + line.y() + " x=" + line.startX() + "]: " + sb);
                }
            }
        }
    }
}
