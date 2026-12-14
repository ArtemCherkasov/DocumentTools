package com.documenttools.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Smoke test for the vendored PDF→DOCX converter: builds a simple PDF in
 * memory, converts it via {@link WordService} and verifies the resulting DOCX.
 */
class WordServiceConversionTest {

    @Test
    void convertsSimplePdfToDocx() throws Exception {
        byte[] pdf = buildPdf("Hello PdfConverter");

        byte[] docx = new WordService().convertPdfToWord(pdf);

        assertTrue(docx.length > 0, "DOCX should not be empty");
        assertEquals('P', docx[0]);
        assertEquals('K', docx[1]);

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            StringBuilder text = new StringBuilder();
            document.getParagraphs().forEach(p -> text.append(p.getText()).append('\n'));
            document.getTables().forEach(t -> t.getRows().forEach(r ->
                    r.getTableCells().forEach(c -> text.append(c.getText()).append('\n'))));
            assertTrue(text.toString().contains("Hello"),
                    "Converted DOCX should contain source text, got: " + text);
        }
    }

    @Test
    void rejectsInvalidPdf() {
        assertThrows(IOException.class,
                () -> new WordService().convertPdfToWord(new byte[]{1, 2, 3}));
    }

    private static byte[] buildPdf(String text) throws IOException {
        try (PDDocument pdf = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            pdf.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(pdf, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                stream.newLineAtOffset(72, 720);
                stream.showText(text);
                stream.endText();
            }
            pdf.save(out);
            return out.toByteArray();
        }
    }
}
