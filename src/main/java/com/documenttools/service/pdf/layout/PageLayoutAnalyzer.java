package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.TableInferrer;
import com.documenttools.service.pdf.model.AnalyzedPage;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.HeaderFooterBand;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.Word;
import com.documenttools.service.pdf.layout.ListDetector;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * PageLayoutAnalyzer — analyzes all pages of a PDF and produces ordered
 * content with correct reading order. Detects and separates header/footer
 * bands from body content. Infers tables from text alignment.
 */
public class PageLayoutAnalyzer {

    private final PageMarginsDetector marginsDetector = new PageMarginsDetector();
    private final ColumnDetector columnDetector = new ColumnDetector();
    private final LineBuilder lineBuilder = new LineBuilder();
    private final HeaderFooterDetector headerFooterDetector = new HeaderFooterDetector();
    private final TableInferrer tableInferrer = new TableInferrer();
    private final ListDetector listDetector = new ListDetector();

    public List<AnalyzedPage> analyze(List<Word> allWords, PDDocument pdf) {
        int pageCount = pdf.getNumberOfPages();
        if (pageCount == 0) return List.of();

        PDRectangle mediaBox = pdf.getPage(0).getMediaBox();
        float pageWidth = mediaBox.getWidth();
        float pageHeight = mediaBox.getHeight();
        PageMargins margins = marginsDetector.detect(allWords, pageWidth, pageHeight);

        List<HeaderFooterBand> bands = headerFooterDetector.detect(allWords, pageCount, margins, pageHeight);

        List<AnalyzedPage> pages = new ArrayList<>();
        for (int i = 0; i < pageCount; i++) {
            final int pageIdx = i;
            List<Word> pageWords = allWords.stream()
                    .filter(w -> w.pageIndex() == pageIdx)
                    .toList();

            List<StyledLine> headerLines = Collections.emptyList();
            List<StyledLine> footerLines = Collections.emptyList();

            List<Word> contentWords = new ArrayList<>();
            for (Word w : pageWords) {
                if (!HeaderFooterDetector.isInBand(w, bands, pageHeight)) {
                    contentWords.add(w);
                }
            }

            for (HeaderFooterBand band : bands) {
                if (i >= band.startPage() && i <= band.endPage()) {
                    if (band.isHeader()) {
                        headerLines = band.lines();
                    } else {
                        footerLines = band.lines();
                    }
                }
            }

            AnalyzedPage page = analyzePage(i, contentWords, margins, pageWidth, pageHeight,
                    headerLines, footerLines);
            pages.add(page);
        }
        return pages;
    }

    private AnalyzedPage analyzePage(int pageIndex, List<Word> pageWords,
                                      PageMargins margins, float pageWidth, float pageHeight,
                                      List<StyledLine> headerLines, List<StyledLine> footerLines) {
        if (pageWords.isEmpty()) {
            return new AnalyzedPage(pageIndex, margins, headerLines, footerLines,
                    Collections.emptyList());
        }

        ColumnRegion contentRegion = new ColumnRegion(
                margins.left(), margins.right(), margins.top(), pageHeight);

        List<ColumnRegion> columns = columnDetector.detectColumns(pageWords, contentRegion);

        List<ContentBlock> content = new ArrayList<>();
        for (ColumnRegion col : columns) {
            List<StyledLine> lines = lineBuilder.buildLines(pageWords, col);
            if (lines.isEmpty()) continue;

            List<ContentBlock> blocks = tableInferrer.inferTablesAndText(lines, col);
            // Detect lists in paragraph blocks
            List<ContentBlock> processed = new ArrayList<>();
            for (ContentBlock block : blocks) {
                if (block instanceof ContentBlock.ParagraphBlock pb) {
                    List<Paragraph> detected = listDetector.detectLists(List.of(pb.paragraph()));
                    for (Paragraph p : detected) {
                        processed.add(new ContentBlock.ParagraphBlock(p));
                    }
                } else {
                    processed.add(block);
                }
            }
            content.addAll(processed);
        }

        return new AnalyzedPage(pageIndex, margins, headerLines, footerLines, content);
    }
}
