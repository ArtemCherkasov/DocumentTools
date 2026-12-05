package com.documenttools.service;

import com.documenttools.service.pdf.DocxAssembler;
import com.documenttools.service.pdf.HyperlinkExtractor;
import com.documenttools.service.pdf.LineSegmentExtractor;
import com.documenttools.service.pdf.PdfImageExtractor;
import com.documenttools.service.pdf.WordExtractor;
import com.documenttools.service.pdf.model.AnalyzedPage;
import com.documenttools.service.pdf.model.ExtractedImage;
import com.documenttools.service.pdf.model.Hyperlink;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.PageSegments;
import com.documenttools.service.pdf.model.Word;
import com.documenttools.service.pdf.layout.PageLayoutAnalyzer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * WordService — Converts a PDF document to a Word (.docx) document.
 * Thin orchestrator: extraction → layout analysis → DOCX assembly.
 */
@Service
public class WordService {

    private static final int PIXEL_TO_EMU = 9525;
    private static final int RENDER_DPI = 150;

    static {
        System.setProperty("java.awt.headless", "true");
    }

    private final WordExtractor wordExtractor;
    private final PageLayoutAnalyzer layoutAnalyzer;
    private final DocxAssembler docxAssembler;
    private final PdfImageExtractor imageExtractor;
    private final HyperlinkExtractor hyperlinkExtractor;
    private final LineSegmentExtractor lineSegmentExtractor;

    public WordService() throws IOException {
        this.wordExtractor = new WordExtractor();
        this.layoutAnalyzer = new PageLayoutAnalyzer();
        this.docxAssembler = new DocxAssembler();
        this.imageExtractor = new PdfImageExtractor();
        this.hyperlinkExtractor = new HyperlinkExtractor();
        this.lineSegmentExtractor = new LineSegmentExtractor();
    }

    public byte[] convertPdfToWord(byte[] pdfBytes) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            // Extract vector line segments from a separate document copy to avoid
            // PDFStreamEngine side effects on the main document
            List<PageSegments> pageSegments = new java.util.ArrayList<>();
            try (PDDocument segPdf = Loader.loadPDF(pdfBytes)) {
                for (int i = 0; i < segPdf.getNumberOfPages(); i++) {
                    pageSegments.add(lineSegmentExtractor.extractSegments(segPdf, i));
                }
            }

            // [A] Extraction
            List<Word> words = wordExtractor.extractAllWords(pdf);
            List<Hyperlink> hyperlinks = hyperlinkExtractor.extractAll(pdf);

            // Extract images per page
            List<List<ExtractedImage>> pageImages = new java.util.ArrayList<>();
            for (int i = 0; i < pdf.getNumberOfPages(); i++) {
                pageImages.add(imageExtractor.extractImages(pdf, i));
            }

            // Extract vector line segments per page
            // (already extracted above before word extraction)

            // [B] Analysis — try without segments first (preserves text-based detection)
            List<AnalyzedPage> pages = layoutAnalyzer.analyze(words, pdf, null);

            // If no tables found, re-run with vector segments for line-based detection
            boolean hasTables = pages.stream().anyMatch(p -> p.content().stream()
                    .anyMatch(b -> b instanceof ContentBlock.TableBlock));
            if (!hasTables && !pageSegments.isEmpty()) {
                pages = layoutAnalyzer.analyze(words, pdf, pageSegments);
            }

            // [C] Assembly
            XWPFDocument docx = docxAssembler.assemble(pages, pdf, hyperlinks, pageImages);

            // Fallback: render pages with no text and no images as page images
            for (int i = 0; i < pdf.getNumberOfPages(); i++) {
                if (pageImages.get(i).isEmpty() && pages.get(i).content().isEmpty()) {
                    embedPageAsImage(docx, pdf, i);
                }
            }

            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                docx.write(out);
                docx.close();
                return out.toByteArray();
            }
        }
    }

    private void embedImages(XWPFDocument docx, PDDocument pdf) throws IOException {
        int pageCount = pdf.getNumberOfPages();
        for (int i = 0; i < pageCount; i++) {
            List<ExtractedImage> images = imageExtractor.extractImages(pdf, i);
            for (ExtractedImage img : images) {
                try {
                    XWPFParagraph imgPara = docx.createParagraph();
                    imgPara.setAlignment(ParagraphAlignment.CENTER);
                    XWPFRun imgRun = imgPara.createRun();
                    imgRun.addPicture(
                            new ByteArrayInputStream(img.pngBytes()),
                            XWPFDocument.PICTURE_TYPE_PNG,
                            "image_" + i + ".png",
                            img.widthPx() * PIXEL_TO_EMU,
                            img.heightPx() * PIXEL_TO_EMU);
                } catch (Exception e) {
                    // Skip image if embedding fails
                }
            }

            if (images.isEmpty()) {
                embedPageAsImage(docx, pdf, i);
            }
        }
    }

    private void embedPageAsImage(XWPFDocument docx, PDDocument pdf, int pageIndex) {
        try {
            PDFRenderer renderer = new PDFRenderer(pdf);
            BufferedImage pageImage = renderer.renderImageWithDPI(pageIndex, RENDER_DPI, ImageType.RGB);
            ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
            ImageIO.write(pageImage, "png", pngOut);
            byte[] pngBytes = pngOut.toByteArray();

            XWPFParagraph imgPara = docx.createParagraph();
            imgPara.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun imgRun = imgPara.createRun();
            imgRun.addPicture(
                    new ByteArrayInputStream(pngBytes),
                    XWPFDocument.PICTURE_TYPE_PNG,
                    "page_" + pageIndex + ".png",
                    pageImage.getWidth() * PIXEL_TO_EMU,
                    pageImage.getHeight() * PIXEL_TO_EMU);
        } catch (Exception e) {
            XWPFParagraph para = docx.createParagraph();
            para.createRun().setText("[Страница " + (pageIndex + 1) + " — не удалось извлечь содержимое]");
        }
    }
}
