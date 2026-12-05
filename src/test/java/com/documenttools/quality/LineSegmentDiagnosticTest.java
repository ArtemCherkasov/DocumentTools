package com.documenttools.quality;

import com.documenttools.service.pdf.LineSegmentExtractor;
import com.documenttools.service.pdf.model.PageSegments;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Diagnostic test to inspect extracted line segments from losss.pdf.
 */
class LineSegmentDiagnosticTest {

    @Test
    void dumpSegments() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();

        // Check from.pdf (policy document — should have 0 vector lines)
        Path fromPdf = projectRoot.resolve("tmp/from.pdf");
        byte[] fromBytes = Files.readAllBytes(fromPdf);
        LineSegmentExtractor extractor = new LineSegmentExtractor();
        try (PDDocument doc = Loader.loadPDF(fromBytes)) {
            for (int i = 0; i < Math.min(doc.getNumberOfPages(), 3); i++) {
                PageSegments segs = extractor.extractSegments(doc, i);
                System.out.println("from.pdf Page " + (i + 1) + ": V=" + segs.verticals().size()
                    + " H=" + segs.horizontals().size() + " hasTableLines=" + segs.hasTableLines());
            }
        }

        // Check losss.pdf
        Path pdfPath = projectRoot.resolve("tmp/losss.pdf");

        byte[] pdf = Files.readAllBytes(pdfPath);

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                PageSegments segs = extractor.extractSegments(doc, i);
                System.out.println("=== Page " + (i + 1) + " ===");
                System.out.println("Verticals: " + segs.verticals().size());
                for (PageSegments.VerticalSegment v : segs.verticals()) {
                    System.out.printf("  V x=%.1f y0=%.1f y1=%.1f n=%d%n", v.x(), v.y0(), v.y1(), v.count());
                }
                System.out.println("Horizontals: " + segs.horizontals().size());
                for (PageSegments.HorizontalSegment h : segs.horizontals()) {
                    System.out.printf("  H y=%.1f x0=%.1f x1=%.1f n=%d%n", h.y(), h.x0(), h.x1(), h.count());
                }
                System.out.println("hasTableLines: " + segs.hasTableLines());
                System.out.println();
            }
        }
    }
}
