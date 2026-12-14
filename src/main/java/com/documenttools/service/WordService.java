package com.documenttools.service;

import converter.adapters.docx.DocxExporter;
import converter.adapters.pdfbox.PdfBoxDocumentReaderFactory;
import converter.application.ConversionPipeline;
import converter.application.service.DefaultTableDetector;
import converter.application.service.DefaultTextBinder;
import converter.application.service.DefaultTextBlockBuilder;
import converter.domain.page.DocumentContent;
import converter.port.input.PdfDocumentReader;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;

/**
 * WordService — Converts a PDF document to a Word (.docx) document.
 *
 * Thin wrapper over the vendored {@code converter} pipeline (a fork of
 * https://github.com/ArtemCherkasov/PdfConverter): the PDF is read and analysed
 * in memory and the DOCX is written to a byte array, so conversion never
 * touches the filesystem.
 */
@Service
public class WordService {

    private static final Path SOURCE_NAME = Path.of("document.pdf");

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private final PdfBoxDocumentReaderFactory readerFactory = new PdfBoxDocumentReaderFactory();

    public byte[] convertPdfToWord(byte[] pdfBytes) throws IOException {
        ConversionPipeline pipeline = new ConversionPipeline(
                readerFactory,
                new DefaultTableDetector(),
                new DefaultTextBinder(),
                new DefaultTextBlockBuilder());

        try (PdfDocumentReader reader = readerFactory.open(pdfBytes)) {
            DocumentContent document = pipeline.read(SOURCE_NAME, reader);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            new DocxExporter().write(out, document);
            return out.toByteArray();
        }
    }
}
