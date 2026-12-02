package com.documenttools.quality;

import com.documenttools.service.WordService;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * QualityBaselineTest — converts tmp/from.pdf via WordService and compares
 * the output against tmp/etalon_to.docx using QualityReporter.
 * Prints the baseline metrics (expected to be poor initially).
 */
class QualityBaselineTest {

    @Test
    void measureBaseline() throws Exception {
        Path projectRoot = Path.of("").toAbsolutePath();
        Path pdfPath = projectRoot.resolve("tmp/from.pdf");
        Path etalonPath = projectRoot.resolve("tmp/etalon_to.docx");
        Path outPath = projectRoot.resolve("tmp/to.docx");

        byte[] pdf = Files.readAllBytes(pdfPath);
        byte[] etalon = Files.readAllBytes(etalonPath);

        WordService service = new WordService();
        byte[] generated = service.convertPdfToWord(pdf);
        Files.write(outPath, generated);

        QualityReporter reporter = new QualityReporter();
        QualityReport report = reporter.compare(generated, etalon, pdf);

        System.out.println(report);
        assertNotNull(report, "Quality report should not be null");
    }
}
