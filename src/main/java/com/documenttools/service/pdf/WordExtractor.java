package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.Word;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * WordExtractor — extracts individual words with positional and formatting
 * attributes from all pages of a PDF. Does NOT sort by position (we build
 * reading order in the analysis layer). Produces a flat List<Word>.
 */
public class WordExtractor extends PDFTextStripper {

    private final List<Word> allWords = new ArrayList<>();
    private int currentPageIndex = 0;
    private float currentPageHeight = 0;
    private String currentColor = "000000";

    public WordExtractor() throws IOException {
        super();
        setSortByPosition(false);
    }

    /**
     * Extract words from all pages. Y is converted to top-down
     * (y = pageHeight - YDirAdj) for intuitive layout analysis.
     */
    public List<Word> extractAllWords(PDDocument pdf) throws IOException {
        allWords.clear();
        int pageCount = pdf.getNumberOfPages();
        for (int i = 0; i < pageCount; i++) {
            currentPageIndex = i;
            PDRectangle mediaBox = pdf.getPage(i).getMediaBox();
            currentPageHeight = mediaBox.getUpperRightY();
            setStartPage(i + 1);
            setEndPage(i + 1);
            getText(pdf);
        }
        return new ArrayList<>(allWords);
    }

    @Override
    protected void processTextPosition(TextPosition text) {
        currentColor = PdfFontUtils.resolveColor(getGraphicsState());
        super.processTextPosition(text);
    }

    @Override
    protected void writeString(String text, List<TextPosition> textPositions) {
        if (textPositions == null || textPositions.isEmpty()) return;

        StringBuilder currentText = new StringBuilder();
        String currentFontName = null;
        float currentFontSize = -1;
        boolean currentBold = false;
        boolean currentItalic = false;
        float fragX = Float.MAX_VALUE;
        float fragY = 0;
        float fragWidth = 0;
        float fragHeight = 0;

        float stableFontSize = PdfFontUtils.computeStableFontSize(textPositions);
        String fragColor = currentColor;

        for (TextPosition tp : textPositions) {
            try {
                String ch = tp.getUnicode();
                if (ch == null || ch.isEmpty()) continue;

                String fontName = PdfFontUtils.resolveFontName(tp.getFont());
                float fontSize = stableFontSize;
                boolean bold = PdfFontUtils.isBold(tp.getFont());
                boolean italic = PdfFontUtils.isItalic(tp.getFont());

                if (currentFontName != null &&
                        (!fontName.equals(currentFontName) ||
                         Math.abs(fontSize - currentFontSize) > 2f ||
                         bold != currentBold ||
                         italic != currentItalic)) {
                    flushFragment(currentText, currentFontName, currentFontSize,
                            currentBold, currentItalic, fragColor,
                            fragX, fragY, fragWidth, fragHeight);
                    currentText.setLength(0);
                    fragX = Float.MAX_VALUE;
                    fragWidth = 0;
                }

                float x = tp.getXDirAdj();
                if (x < fragX) fragX = x;
                fragY = tp.getYDirAdj();
                fragWidth = (x + tp.getWidthDirAdj()) - fragX;
                fragHeight = Math.max(fragHeight, tp.getHeightDir());

                currentText.append(ch);
                currentFontName = fontName;
                currentFontSize = fontSize;
                currentBold = bold;
                currentItalic = italic;
            } catch (Exception e) {
                // skip problematic character
            }
        }

        flushFragment(currentText, currentFontName, currentFontSize,
                currentBold, currentItalic, fragColor,
                fragX, fragY, fragWidth, fragHeight);
    }

    private void flushFragment(StringBuilder text, String fontName, float fontSize,
                                boolean bold, boolean italic, String color,
                                float x, float yDirAdj, float width, float height) {
        if (text.length() == 0 || fontName == null) return;
        float yTopDown = currentPageHeight - yDirAdj;
        allWords.add(new Word(
                currentPageIndex, x, yTopDown, width, height,
                text.toString(), fontName, fontSize, bold, italic, color
        ));
    }
}
