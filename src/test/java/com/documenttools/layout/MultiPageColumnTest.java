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
 * MultiPageColumnTest — checks column detection across all pages.
 */
class MultiPageColumnTest {

    @Test
    void checkAllPages() throws Exception {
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

            ColumnDetector cd = new ColumnDetector();
            LineBuilder lb = new LineBuilder();

            for (int pageIdx = 0; pageIdx < pdf.getNumberOfPages(); pageIdx++) {
                final int pi = pageIdx;
                List<Word> pageWords = allWords.stream()
                        .filter(w -> w.pageIndex() == pi)
                        .toList();

                ColumnRegion contentRegion = new ColumnRegion(margins.left(), margins.right(), 0, pageHeight);
                List<ColumnRegion> columns = cd.detectColumns(pageWords, contentRegion);

                System.out.print("Page " + (pageIdx + 1) + ": " + columns.size() + " col(s)");
                for (ColumnRegion col : columns) {
                    System.out.print(" [w=" + Math.round(col.width()) + "]");
                }

                // Show first line of each column
                for (int ci = 0; ci < columns.size(); ci++) {
                    List<StyledLine> lines = lb.buildLines(pageWords, columns.get(ci));
                    if (!lines.isEmpty()) {
                        StringBuilder sb = new StringBuilder();
                        for (var f : lines.get(0).fragments()) sb.append(f.text());
                        String preview = sb.length() > 50 ? sb.substring(0, 50) : sb.toString();
                        System.out.print(" | col" + ci + ": \"" + preview + "\"");
                    }
                }
                System.out.println();
            }
        }
    }
}
