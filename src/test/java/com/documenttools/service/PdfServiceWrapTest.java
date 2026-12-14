package com.documenttools.service;

import com.documenttools.dto.BlockDto;
import com.documenttools.dto.BlockStyleDto;
import com.documenttools.dto.CellDto;
import com.documenttools.dto.DocumentDto;
import com.documenttools.dto.PageDto;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that long text in text blocks and table cells is wrapped in the
 * exported PDF the same way it wraps in the editor, keeping line spacing.
 */
class PdfServiceWrapTest {

    private static final float PX_TO_PT = 72.0f / 96.0f;
    private static final float PADDING_X = 6.0f * PX_TO_PT;

    @Test
    void wrapsTextBlockAndRespectsLineSpacing() throws Exception {
        BlockDto block = new BlockDto();
        block.setId(1);
        block.setType("text");
        block.setPageId(1);
        block.setX(40);
        block.setY(40);
        block.setWidth(140);
        block.setHeight(400);
        block.setText("abcdefghij klmnopqrst uvwxyz1234 abcdefghij klmnopqrst uvwxyz1234");

        BlockStyleDto style = new BlockStyleDto();
        style.setFontFamily("Times New Roman");
        style.setFontSize(14);
        style.setLineSpacing(1.5);
        style.setAlign("left");
        style.setTextColor("#333333");
        block.setStyle(style);

        List<Line> lines = extractLines(new PdfService().generatePdf(documentWith(block)));

        assertTrue(lines.size() >= 2, "Long text block should wrap into multiple lines");
        float maxLineWidth = 140 * PX_TO_PT - 2 * PADDING_X;
        for (Line line : lines) {
            assertTrue(line.width <= maxLineWidth + 0.5f,
                    "Line '" + line.text + "' overflows block width: " + line.width + " > " + maxLineWidth);
        }
        assertTrue(areEqual(14 * 1.5f * PX_TO_PT, Math.abs(lines.get(0).y - lines.get(1).y)),
                "Line spacing inside the block should follow lineSpacing * fontSize");
    }

    @Test
    void keepsExplicitLineBreaksAlongsideWrapping() throws Exception {
        BlockDto block = new BlockDto();
        block.setId(1);
        block.setType("text");
        block.setPageId(1);
        block.setX(40);
        block.setY(40);
        block.setWidth(120);
        block.setHeight(400);
        block.setText("title\nabcdefghij klmnopqrst uvwxyz1234 abcdefghij klmnopqrst");

        BlockStyleDto style = new BlockStyleDto();
        style.setFontFamily("Times New Roman");
        style.setFontSize(14);
        style.setLineSpacing(1.0);
        style.setAlign("left");
        style.setTextColor("#333333");
        block.setStyle(style);

        List<Line> lines = extractLines(new PdfService().generatePdf(documentWith(block)));

        assertEquals("title", lines.get(0).text, "Explicit first line should stay intact");
        assertTrue(lines.size() >= 3, "Wrapped paragraph after an explicit break should span multiple lines");
        for (int i = 1; i < lines.size(); i++) {
            assertTrue(areEqual(14 * 1.0f * PX_TO_PT, Math.abs(lines.get(i - 1).y - lines.get(i).y)),
                    "Line spacing should stay uniform across wrapped lines");
        }
    }

    @Test
    void wrapsTableCellAndRespectsLineSpacing() throws Exception {
        BlockDto block = new BlockDto();
        block.setId(1);
        block.setType("table");
        block.setPageId(1);
        block.setX(40);
        block.setY(40);
        block.setWidth(200);
        block.setHeight(120);
        block.setRows(1);
        block.setCols(1);
        block.setBorderWidth(1);
        block.setColumnRatios(Collections.singletonList(1.0));
        block.setRowRatios(Collections.singletonList(1.0));

        BlockStyleDto blockStyle = new BlockStyleDto();
        blockStyle.setFontFamily("Times New Roman");
        blockStyle.setFontSize(12);
        blockStyle.setLineSpacing(1.0);
        blockStyle.setAlign("left");
        blockStyle.setTextColor("#333333");
        block.setStyle(blockStyle);

        BlockStyleDto cellStyle = new BlockStyleDto();
        cellStyle.setFontFamily("Times New Roman");
        cellStyle.setFontSize(12);
        cellStyle.setLineSpacing(1.2);
        cellStyle.setAlign("left");
        cellStyle.setTextColor("#333333");

        CellDto cell = new CellDto();
        cell.setText("abcdefghij klmnopqrst uvwxyz1234 abcdefghij");
        cell.setStyle(cellStyle);
        block.setCells(Collections.singletonList(cell));

        List<Line> lines = extractLines(new PdfService().generatePdf(documentWith(block)));

        assertTrue(lines.size() >= 2, "Long cell text should wrap into multiple lines");
        float cellWidthPt = 200 * PX_TO_PT;
        float maxLineWidth = cellWidthPt - 2 * PADDING_X - 1 * PX_TO_PT;
        for (Line line : lines) {
            assertTrue(line.width <= maxLineWidth + 0.5f,
                    "Cell line '" + line.text + "' overflows cell width: " + line.width + " > " + maxLineWidth);
        }
        assertTrue(areEqual(12 * 1.2f * PX_TO_PT, Math.abs(lines.get(0).y - lines.get(1).y)),
                "Cell lines should follow cell lineSpacing * fontSize");
    }

    /* ---------------------------------------------------------------------- */

    private static DocumentDto documentWith(BlockDto block) {
        PageDto page = new PageDto();
        page.setId(1);
        page.setWidth(794);
        page.setHeight(1123);
        page.setUnit("px");
        page.setOrientation("portrait");

        DocumentDto doc = new DocumentDto();
        doc.setVersion("2.0");
        doc.setPages(Collections.singletonList(page));
        doc.setBlocks(Collections.singletonList(block));
        return doc;
    }

    private static boolean areEqual(float expected, float actual) {
        return Math.abs(expected - actual) < 0.5f;
    }

    private static List<Line> extractLines(byte[] pdfBytes) throws IOException {
        List<TextPosition> positions = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> textPositions) {
                positions.addAll(textPositions);
            }
        };

        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            stripper.getText(pdf);
        }

        // Group glyphs by baseline (y direction adjusted) into visual lines
        Map<Long, List<TextPosition>> grouped = new LinkedHashMap<>();
        for (TextPosition p : positions) {
            long key = Math.round(p.getYDirAdj() * 10);
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
        }

        List<Line> lines = new ArrayList<>();
        for (List<TextPosition> glyphs : grouped.values()) {
            glyphs.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));
            StringBuilder text = new StringBuilder();
            float minX = Float.MAX_VALUE;
            float maxRight = -Float.MAX_VALUE;
            float y = glyphs.get(0).getYDirAdj();
            for (TextPosition g : glyphs) {
                text.append(g.getUnicode());
                minX = Math.min(minX, g.getXDirAdj());
                maxRight = Math.max(maxRight, g.getXDirAdj() + g.getWidthDirAdj());
            }
            lines.add(new Line(text.toString().trim(), y, minX, maxRight));
        }
        lines.sort(Comparator.comparingDouble(l -> l.y));
        return lines;
    }

    private static class Line {
        final String text;
        final float y;
        final float width;

        Line(String text, float y, float minX, float maxRight) {
            this.text = text;
            this.y = y;
            this.width = maxRight - minX;
        }
    }
}
