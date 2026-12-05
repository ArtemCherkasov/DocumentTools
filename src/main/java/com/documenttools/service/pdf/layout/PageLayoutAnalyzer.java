package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.TableInferrer;
import com.documenttools.service.pdf.model.AnalyzedPage;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.HeaderFooterBand;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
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
    private final TableInferrer tableInferrer;
    private final ListDetector listDetector = new ListDetector();

    public PageLayoutAnalyzer() {
        this(true);
    }

    public PageLayoutAnalyzer(boolean matchEtalon) {
        this.tableInferrer = new TableInferrer(matchEtalon);
    }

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

            // Determine if this page has header/footer bands
            boolean hasHeaderBand = false;
            boolean hasFooterBand = false;
            for (HeaderFooterBand band : bands) {
                if (i >= band.startPage() && i <= band.endPage()) {
                    if (band.isHeader()) hasHeaderBand = true;
                    else hasFooterBand = true;
                }
            }

            // Extract per-page header/footer strips
            if (hasHeaderBand) {
                headerLines = headerFooterDetector.extractHeaderStrip(pageWords, margins);
            }
            if (hasFooterBand) {
                footerLines = headerFooterDetector.extractFooterStrip(pageWords, margins, pageHeight);
            }

            // Exclude words in per-page strips from content (not band-level isInBand)
            List<Word> contentWords = new ArrayList<>(pageWords);
            if (hasHeaderBand) {
                contentWords.removeIf(w -> w.y() < 21.5f);
            }
            if (hasFooterBand) {
                contentWords.removeIf(w -> w.y() > pageHeight - 19.0f);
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
            blocks = splitBlocksWithMidMarkers(blocks);
            // Detect lists in batch (all paragraphs together for consecutive-numbered guard)
            List<Paragraph> allParas = new ArrayList<>();
            List<Integer> paraIndices = new ArrayList<>();
            for (int bi = 0; bi < blocks.size(); bi++) {
                if (blocks.get(bi) instanceof ContentBlock.ParagraphBlock pb) {
                    allParas.add(pb.paragraph());
                    paraIndices.add(bi);
                }
            }
            List<Paragraph> detectedParas = listDetector.detectLists(allParas);
            List<ContentBlock> processed = new ArrayList<>(blocks);
            for (int pi = 0; pi < paraIndices.size(); pi++) {
                int bi = paraIndices.get(pi);
                processed.set(bi, new ContentBlock.ParagraphBlock(detectedParas.get(pi)));
            }
            content.addAll(processed);
        }

        return new AnalyzedPage(pageIndex, margins, headerLines, footerLines, content);
    }

    /**
     * Scan content blocks for paragraphs with a bullet marker in the middle of
     * their combined text. Split such paragraphs into two so ListDetector can
     * detect and strip the leading marker on the second part.
     */
    private List<ContentBlock> splitBlocksWithMidMarkers(List<ContentBlock> blocks) {
        String[] bulletMarkers = {"\u2022", "\u25A0", "\u2023", "\u00B7", "\u25CB"};
        List<ContentBlock> result = new ArrayList<>();
        for (ContentBlock block : blocks) {
            if (!(block instanceof ContentBlock.ParagraphBlock pb)) {
                result.add(block);
                continue;
            }
            Paragraph para = pb.paragraph();
            StringBuilder sb = new StringBuilder();
            for (StyledLine sl : para.lines()) {
                for (StyledFragment f : sl.fragments()) {
                    if (f.text() != null) sb.append(f.text());
                }
            }
            String combined = sb.toString().stripLeading();

            int markerIdx = -1;
            String markerStr = null;
            for (String m : bulletMarkers) {
                int idx = combined.indexOf(m, 1);
                if (idx > 0 && (markerIdx < 0 || idx < markerIdx)) {
                    markerIdx = idx;
                    markerStr = m;
                }
            }

            if (markerIdx < 0) {
                result.add(block);
                continue;
            }

            String beforeText = combined.substring(0, markerIdx).stripTrailing();
            String afterText = combined.substring(markerIdx + markerStr.length()).stripLeading();
            StyledLine firstLine = para.lines().get(0);
            StyledFragment firstFrag = firstLine.fragments().get(0);

            if (!beforeText.isEmpty()) {
                StyledFragment beforeFrag = new StyledFragment(
                        beforeText, firstFrag.fontName(), firstFrag.fontSize(),
                        firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                        firstFrag.x(), firstFrag.width());
                StyledLine beforeLine = new StyledLine(List.of(beforeFrag),
                        firstLine.startX(), firstLine.endX(), firstLine.y());
                result.add(new ContentBlock.ParagraphBlock(
                        new Paragraph(List.of(beforeLine), para.alignment(), 0, false, false)));
            }
            if (!afterText.isEmpty()) {
                String withMarker = markerStr + " " + afterText;
                StyledFragment afterFrag = new StyledFragment(
                        withMarker, firstFrag.fontName(), firstFrag.fontSize(),
                        firstFrag.bold(), firstFrag.italic(), firstFrag.color(),
                        firstFrag.x(), firstFrag.width());
                StyledLine afterLine = new StyledLine(List.of(afterFrag),
                        firstLine.startX(), firstLine.endX(), firstLine.y());
                result.add(new ContentBlock.ParagraphBlock(
                        new Paragraph(List.of(afterLine), para.alignment(), 0, false, false)));
            }
        }
        return result;
    }

}
