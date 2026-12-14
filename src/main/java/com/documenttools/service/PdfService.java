package com.documenttools.service;

import com.documenttools.dto.BlockDto;
import com.documenttools.dto.BlockStyleDto;
import com.documenttools.dto.CellDto;
import com.documenttools.dto.DocumentDto;
import com.documenttools.dto.PageDto;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.stream.Collectors;

/**
 * PdfService — Generates a PDF document from the editor's JSON model using
 * Apache PDFBox 3.0 with embedded TrueType fonts.
 *
 * Supports: multi-page, page orientation, block opacity, tables, and
 * repeated images (by reference).
 */
@Service
public class PdfService {

    private static final float PX_TO_PT  = 72.0f / 96.0f;
    private static final float PADDING_X = 6.0f * PX_TO_PT;
    private static final float PADDING_Y = 4.0f * PX_TO_PT;

    private static final String[][] FONT_FILES = {
        {"times-r",  "/fonts/times.ttf"},
        {"times-b",  "/fonts/timesbd.ttf"},
        {"times-i",  "/fonts/timesi.ttf"},
        {"times-bi", "/fonts/timesbi.ttf"},
        {"cour-r",   "/fonts/cour.ttf"},
        {"cour-b",   "/fonts/courbd.ttf"},
        {"cour-i",   "/fonts/couri.ttf"},
        {"cour-bi",  "/fonts/courbi.ttf"},
    };

    public byte[] generatePdf(DocumentDto document) throws IOException {
        List<PageDto> pages = resolvePages(document);
        Map<String, PDFont> fontCache = new HashMap<>();

        try (PDDocument pdf = new PDDocument()) {
            for (PageDto page : pages) {
                float pageWidthPt  = (float) page.getWidth()  * PX_TO_PT;
                float pageHeightPt = (float) page.getHeight() * PX_TO_PT;
                PDPage pdPage = new PDPage(new PDRectangle(pageWidthPt, pageHeightPt));
                pdf.addPage(pdPage);

                try (PDPageContentStream content = new PDPageContentStream(pdf, pdPage)) {
                    List<BlockDto> blocksForPage = getBlocksForPage(document, page, pages);
                    for (BlockDto block : blocksForPage) {
                        float x = (float) block.getX() * PX_TO_PT;
                        float y = pageHeightPt - (float) (block.getY() + block.getHeight()) * PX_TO_PT;
                        float w = (float) block.getWidth() * PX_TO_PT;
                        float h = (float) block.getHeight() * PX_TO_PT;

                        // Apply opacity
                        PDExtendedGraphicsState gs = null;
                        if (block.getOpacity() < 100) {
                            gs = new PDExtendedGraphicsState();
                            gs.setNonStrokingAlphaConstant(block.getOpacity() / 100f);
                            gs.setStrokingAlphaConstant(block.getOpacity() / 100f);
                            content.setGraphicsStateParameters(gs);
                        }

                        if ("image".equals(block.getType()) && block.getSrc() != null) {
                            drawImage(content, pdf, block.getSrc(), x, y, w, h);
                        } else if ("table".equals(block.getType())) {
                            drawTable(content, pdf, fontCache, block, x, y, w, h);
                        } else {
                            drawTextBlock(content, pdf, fontCache, block, x, y, w, h);
                        }

                        // Reset opacity by setting back to default
                        if (gs != null) {
                            PDExtendedGraphicsState reset = new PDExtendedGraphicsState();
                            reset.setNonStrokingAlphaConstant(1.0f);
                            reset.setStrokingAlphaConstant(1.0f);
                            content.setGraphicsStateParameters(reset);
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
    /*  Page resolution & block filtering                                     */
    /* ---------------------------------------------------------------------- */

    private List<PageDto> resolvePages(DocumentDto document) {
        if (document.getPages() != null && !document.getPages().isEmpty()) {
            return document.getPages();
        }
        if (document.getPage() != null) {
            return Collections.singletonList(document.getPage());
        }
        return Collections.singletonList(new PageDto());
    }

    private List<BlockDto> getBlocksForPage(DocumentDto document, PageDto page, List<PageDto> allPages) {
        if (document.getBlocks() == null) return Collections.emptyList();

        int pageIndex = allPages.indexOf(page);
        List<BlockDto> result = new ArrayList<>();

        for (BlockDto block : document.getBlocks()) {
            if (block.getPageId() == page.getId()) {
                result.add(block);
            } else if ("image".equals(block.getType()) && block.isRepeatInDocument()) {
                int blockPageIndex = -1;
                for (int i = 0; i < allPages.size(); i++) {
                    if (allPages.get(i).getId() == block.getPageId()) {
                        blockPageIndex = i;
                        break;
                    }
                }
                if (blockPageIndex != -1 && blockPageIndex <= pageIndex) {
                    result.add(block);
                }
            }
        }
        return result;
    }

    /* ---------------------------------------------------------------------- */
    /*  Drawing methods                                                       */
    /* ---------------------------------------------------------------------- */

    private void drawTextBlock(PDPageContentStream content, PDDocument pdf,
                               Map<String, PDFont> fontCache, BlockDto block,
                               float x, float y, float w, float h) throws IOException {
        BlockStyleDto style = block.getStyle();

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

        float contentWidth = Math.max(fontSize, w - 2 * PADDING_X);
        List<String> lines = wrapText(block.getText(), font, fontSize, contentWidth);
        float lineStep = fontSize * lineSpace;
        float startY = y + h - PADDING_Y - fontSize;

        for (int i = 0; i < lines.size(); i++) {
            String line  = lines.get(i);
            float  lineY = startY - i * lineStep;
            if (lineY < y) break; // clip to block bounds, like overflow:hidden in the editor
            if (line.isEmpty()) continue;
            float  textX = calculateTextX(line, style.getAlign(), x, w, font, fontSize);

            content.beginText();
            content.setFont(font, fontSize);
            content.setNonStrokingColor(textColor);
            content.newLineAtOffset(textX, lineY);
            content.showText(line);
            content.endText();
        }
    }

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

    private void drawTable(PDPageContentStream content, PDDocument pdf,
                           Map<String, PDFont> fontCache, BlockDto block,
                           float x, float y, float w, float h) throws IOException {
        int rows = block.getRows();
        int cols = block.getCols();
        int borderWidth = block.getBorderWidth();
        List<Double> colRatios = block.getColumnRatios();
        List<Double> rowRatios = block.getRowRatios();
        List<CellDto> cells = block.getCells();

        // Calculate cell positions
        float[] colWidths = new float[cols];
        float[] rowHeights = new float[rows];
        float colSum = 0f, rowSum = 0f;
        for (int c = 0; c < cols; c++) {
            colWidths[c] = (float) (colRatios != null && c < colRatios.size() ? colRatios.get(c) : 1.0 / cols) * w;
            colSum += colWidths[c];
        }
        for (int r = 0; r < rows; r++) {
            rowHeights[r] = (float) (rowRatios != null && r < rowRatios.size() ? rowRatios.get(r) : 1.0 / rows) * h;
            rowSum += rowHeights[r];
        }
        // Normalize
        for (int c = 0; c < cols; c++) colWidths[c] = colWidths[c] * w / colSum;
        for (int r = 0; r < rows; r++) rowHeights[r] = rowHeights[r] * h / rowSum;

        // Draw borders
        if (borderWidth > 0) {
            content.setStrokingColor(Color.GRAY);
            content.setLineWidth(borderWidth * PX_TO_PT);

            // Outer border
            content.addRect(x, y, w, h);
            content.stroke();

            // Inner vertical lines
            float cx = x;
            for (int c = 0; c < cols - 1; c++) {
                cx += colWidths[c];
                content.moveTo(cx, y);
                content.lineTo(cx, y + h);
                content.stroke();
            }

            // Inner horizontal lines
            float cy = y;
            for (int r = 0; r < rows - 1; r++) {
                cy += rowHeights[r];
                content.moveTo(x, cy);
                content.lineTo(x + w, cy);
                content.stroke();
            }
        }

        // Draw cell text
        float cellY = y + h;
        for (int r = 0; r < rows; r++) {
            cellY -= rowHeights[r];
            float cellX = x;
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                CellDto cell = (cells != null && idx < cells.size()) ? cells.get(idx) : null;
                if (cell != null && cell.getText() != null && !cell.getText().isEmpty()) {
                    BlockStyleDto cellStyle = cell.getStyle() != null ? cell.getStyle() : block.getStyle();
                    if (cellStyle == null) cellStyle = block.getStyle();

                    PDFont font = getFont(pdf, fontCache, cellStyle);
                    float fontSize = cellStyle.getFontSize() * PX_TO_PT;
                    Color textColor = parseColor(cellStyle.getTextColor(), Color.BLACK);

                    float cellBorder = borderWidth > 0 ? borderWidth * PX_TO_PT : 0f;
                    float contentWidth = Math.max(fontSize, colWidths[c] - 2 * PADDING_X - cellBorder);
                    List<String> lines = wrapText(cell.getText(), font, fontSize, contentWidth);
                    float lineStep = fontSize * (float) cellStyle.getLineSpacing();
                    float startY = cellY + rowHeights[r] - PADDING_Y - fontSize;

                    for (int i = 0; i < lines.size(); i++) {
                        String line = lines.get(i);
                        float lineY = startY - i * lineStep;
                        if (lineY < cellY) break; // don't overflow cell
                        if (line.isEmpty()) continue;
                        float textX = calculateTextX(line, cellStyle.getAlign(), cellX, colWidths[c], font, fontSize);

                        content.beginText();
                        content.setFont(font, fontSize);
                        content.setNonStrokingColor(textColor);
                        content.newLineAtOffset(textX, lineY);
                        content.showText(line);
                        content.endText();
                    }
                }
                cellX += colWidths[c];
            }
        }
    }

    /* ---------------------------------------------------------------------- */
    /*  Helpers                                                               */
    /* ---------------------------------------------------------------------- */

    private PDFont getFont(PDDocument pdf, Map<String, PDFont> cache,
                           BlockStyleDto style) throws IOException {
        String  family = (style == null || style.getFontFamily() == null) ? "" : style.getFontFamily();
        boolean bold   = style != null && style.isBold();
        boolean italic = style != null && style.isItalic();

        String key;
        if (family.contains("Courier")) {
            if (bold && italic) key = "cour-bi";
            else if (bold) key = "cour-b";
            else if (italic) key = "cour-i";
            else key = "cour-r";
        } else {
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

    /* ---------------------------------------------------------------------- */
    /*  Text wrapping (mirrors the editor's word-wrap + overflow-wrap: break-word) */
    /* ---------------------------------------------------------------------- */

    /**
     * Splits text into rendered lines: explicit line breaks are preserved and
     * lines wider than {@code maxWidth} are wrapped at whitespace, falling back
     * to character breaks for words that do not fit on a line by themselves.
     */
    private List<String> wrapText(String text, PDFont font, float fontSize, float maxWidth)
            throws IOException {
        List<String> lines = new ArrayList<>();
        if (text == null) return lines;

        String normalized = text.replace("\r\n", "\n")
                                .replace('\r', '\n')
                                .replace("\t", "        ");
        String[] paragraphs = normalized.split("\n", -1);
        for (String paragraph : paragraphs) {
            if (paragraph.isEmpty()) {
                lines.add("");
            } else {
                wrapParagraph(paragraph, font, fontSize, maxWidth, lines);
            }
        }
        return lines;
    }

    private void wrapParagraph(String paragraph, PDFont font, float fontSize,
                               float maxWidth, List<String> out) throws IOException {
        int len = paragraph.length();
        int i = 0;
        StringBuilder line = new StringBuilder();

        while (i < len) {
            boolean isSpace = Character.isWhitespace(paragraph.charAt(i));
            int j = i;
            while (j < len && Character.isWhitespace(paragraph.charAt(j)) == isSpace) j++;
            String token = paragraph.substring(i, j);
            i = j;

            if (isSpace) {
                // Trailing spaces at a wrap point are dropped, as in CSS
                if (line.length() > 0 && measure(line + token, font, fontSize) > maxWidth) {
                    out.add(rstrip(line.toString()));
                    line.setLength(0);
                } else {
                    line.append(token);
                }
                continue;
            }

            if (measure(line + token, font, fontSize) <= maxWidth) {
                line.append(token);
                continue;
            }

            if (line.length() > 0) {
                out.add(rstrip(line.toString()));
                line.setLength(0);
            }

            if (measure(token, font, fontSize) <= maxWidth) {
                line.append(token);
            } else {
                // overflow-wrap: break-word
                for (int k = 0; k < token.length(); k++) {
                    String ch = String.valueOf(token.charAt(k));
                    if (line.length() > 0 && measure(line + ch, font, fontSize) > maxWidth) {
                        out.add(line.toString());
                        line.setLength(0);
                    }
                    line.append(ch);
                }
            }
        }
        out.add(rstrip(line.toString()));
    }

    private float measure(String text, PDFont font, float fontSize) throws IOException {
        if (text.isEmpty()) return 0f;
        return font.getStringWidth(text) / 1000f * fontSize;
    }

    private String rstrip(String text) {
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }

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

    private Color parseColor(String hex, Color fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            if (hex.startsWith("#")) {
                return Color.decode(hex);
            }
        } catch (NumberFormatException e) {
            // ignore
        }
        return fallback;
    }
}
