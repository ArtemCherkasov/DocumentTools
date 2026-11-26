package com.documenttools.service;

import com.documenttools.dto.BlockDto;
import com.documenttools.dto.BlockStyleDto;
import com.documenttools.dto.DocumentDto;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * PdfService — Generates a PDF document from the editor's JSON model using
 * Apache PDFBox 3.0 with embedded TrueType fonts (Times New Roman, Courier New)
 * that fully support Cyrillic text.
 *
 * Coordinate conversion:
 *   - Browser pixels → PDF points: pt = px × 72 / 96
 *   - Y-axis flip: pdfY = pageHeight − (browserY + blockHeight)
 */
@Service
public class PdfService {

    private static final float PX_TO_PT  = 72.0f / 96.0f;
    private static final float PADDING_X = 6.0f * PX_TO_PT;
    private static final float PADDING_Y = 4.0f * PX_TO_PT;

    /** Font resource paths keyed by family-variant */
    private static final String[][] FONT_FILES = {
        // {key, resourcePath}
        {"times-r",  "/fonts/times.ttf"},
        {"times-b",  "/fonts/timesbd.ttf"},
        {"times-i",  "/fonts/timesi.ttf"},
        {"times-bi", "/fonts/timesbi.ttf"},
        {"cour-r",   "/fonts/cour.ttf"},
        {"cour-b",   "/fonts/courbd.ttf"},
        {"cour-i",   "/fonts/couri.ttf"},
        {"cour-bi",  "/fonts/courbi.ttf"},
    };

    /**
     * Generate a PDF byte[] from the document DTO.
     *
     * @param document the full document model
     * @return PDF file as bytes
     * @throws IOException if PDF generation fails
     */
    public byte[] generatePdf(DocumentDto document) throws IOException {
        try (PDDocument pdf = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);

            float pageHeightPt = PDRectangle.A4.getHeight();
            Map<String, PDFont> fontCache = new HashMap<>();

            try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                if (document.getBlocks() != null) {
                    for (BlockDto block : document.getBlocks()) {
                        float x = (float) block.getX() * PX_TO_PT;
                        float y = pageHeightPt - (float) (block.getY() + block.getHeight()) * PX_TO_PT;
                        float w = (float) block.getWidth() * PX_TO_PT;
                        float h = (float) block.getHeight() * PX_TO_PT;

                        if ("image".equals(block.getType()) && block.getSrc() != null) {
                            drawImage(content, pdf, block.getSrc(), x, y, w, h);
                        } else {
                            drawTextBlock(content, pdf, fontCache, block, x, y, w, h);
                        }
                    }
                }
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            pdf.save(baos);
            return baos.toByteArray();
        }
    }

    /* ---------------------------------------------------------------------- */

    /**
     * Draw a text block: optional background fill + formatted multi-line text.
     */
    private void drawTextBlock(PDPageContentStream content, PDDocument pdf,
                               Map<String, PDFont> fontCache, BlockDto block,
                               float x, float y, float w, float h) throws IOException {
        BlockStyleDto style = block.getStyle();

        // Draw background rectangle if a non-transparent colour is set
        if (style != null && style.getBgColor() != null
                && !style.getBgColor().equals("transparent")) {
            content.setNonStrokingColor(parseColor(style.getBgColor(), Color.WHITE));
            content.addRect(x, y, w, h);
            content.fill();
        }

        if (block.getText() == null || block.getText().isEmpty()) return;
        if (style == null) return;

        PDFont font      = getFont(pdf, fontCache, style);
        float  fontSize  = style.getFontSize() * PX_TO_PT;
        float  lineSpace = (float) style.getLineSpacing();
        Color  textColor = parseColor(style.getTextColor(), Color.BLACK);

        String[] lines = block.getText().split("\n", -1);

        // First-line baseline: top of block minus padding minus font size
        float startY = y + h - PADDING_Y - fontSize;

        for (int i = 0; i < lines.length; i++) {
            String line  = lines[i];
            float  lineY = startY - i * fontSize * lineSpace;
            float  textX = calculateTextX(line, style.getAlign(), x, w, font, fontSize);

            content.beginText();
            content.setFont(font, fontSize);
            content.setNonStrokingColor(textColor);
            content.newLineAtOffset(textX, lineY);
            content.showText(line);
            content.endText();
        }
    }

    /**
     * Draw an image block from a base64 data URL.
     */
    private void drawImage(PDPageContentStream content, PDDocument pdf,
                           String src, float x, float y, float w, float h) throws IOException {
        String base64 = src;
        if (base64.contains(",")) {
            base64 = base64.substring(base64.indexOf(',') + 1);
        }
        byte[] imageBytes = Base64.getDecoder().decode(base64);
        PDImageXObject pdImage = PDImageXObject.createFromByteArray(pdf, imageBytes, "block-image");
        content.drawImage(pdImage, x, y, w, h);
    }

    /* ---------------------------------------------------------------------- */
    /*  Helpers                                                               */
    /* ---------------------------------------------------------------------- */

    /**
     * Resolve an embedded TrueType font for the given style.
     * Fonts are loaded lazily and cached per PDDocument.
     */
    private PDFont getFont(PDDocument pdf, Map<String, PDFont> cache,
                           BlockStyleDto style) throws IOException {
        String  family = style.getFontFamily() == null ? "" : style.getFontFamily();
        boolean bold   = style.isBold();
        boolean italic = style.isItalic();

        String key;
        if (family.contains("Courier")) {
            key = "cour-" + (bold ? "b" : "r") + (italic ? "i" : "");
            if (bold && !italic) key = "cour-b";
            else if (!bold && italic) key = "cour-i";
            else if (bold && italic) key = "cour-bi";
            else key = "cour-r";
        } else {
            // Times New Roman (default)
            if (bold && italic) key = "times-bi";
            else if (bold) key = "times-b";
            else if (italic) key = "times-i";
            else key = "times-r";
        }

        if (!cache.containsKey(key)) {
            String resourcePath = null;
            for (String[] entry : FONT_FILES) {
                if (entry[0].equals(key)) {
                    resourcePath = entry[1];
                    break;
                }
            }
            if (resourcePath == null) {
                throw new IOException("Unknown font key: " + key);
            }
            try (InputStream is = getClass().getResourceAsStream(resourcePath)) {
                if (is == null) {
                    throw new IOException("Font resource not found: " + resourcePath);
                }
                cache.put(key, PDType0Font.load(pdf, is));
            }
        }
        return cache.get(key);
    }

    /**
     * Calculate the X position of a text line based on alignment.
     */
    private float calculateTextX(String line, String align, float blockX, float blockW,
                                 PDFont font, float fontSize) throws IOException {
        if (align == null || "left".equals(align)) {
            return blockX + PADDING_X;
        }
        float textWidth = font.getStringWidth(line) / 1000f * fontSize;
        if ("center".equals(align)) {
            return blockX + (blockW - textWidth) / 2f;
        }
        if ("right".equals(align)) {
            return blockX + blockW - PADDING_X - textWidth;
        }
        return blockX + PADDING_X;
    }

    /**
     * Parse a hex colour string (#RRGGBB) to java.awt.Color.
     */
    private Color parseColor(String hex, Color fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            if (hex.startsWith("#")) {
                return Color.decode(hex);
            }
        } catch (NumberFormatException e) {
            // ignore — return fallback
        }
        return fallback;
    }
}
