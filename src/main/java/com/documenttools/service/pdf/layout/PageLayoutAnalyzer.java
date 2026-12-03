package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.TableInferrer;
import com.documenttools.service.pdf.model.AnalyzedPage;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.HeaderFooterBand;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TableCell;
import com.documenttools.service.pdf.model.TableData;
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
        List<ColumnRegion> blockColumns = new ArrayList<>();
        for (ColumnRegion col : columns) {
            List<StyledLine> lines = lineBuilder.buildLines(pageWords, col);
            if (lines.isEmpty()) continue;

            List<ContentBlock> blocks = tableInferrer.inferTablesAndText(lines, col);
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
            for (ContentBlock cb : processed) {
                content.add(cb);
                blockColumns.add(col);
            }
        }

        // Merge tables split across X-columns at the same Y level
        // content = mergeCrossColumnTables(content, blockColumns);

        return new AnalyzedPage(pageIndex, margins, headerLines, footerLines, content);
    }

    /**
     * Merge adjacent TableBlocks from different columns with overlapping Y ranges
     * and the same row count (tables split by X-cut).
     */
    private List<ContentBlock> mergeCrossColumnTables(List<ContentBlock> content,
                                                        List<ColumnRegion> blockColumns) {
        if (content.size() < 2) return content;

        List<ContentBlock> result = new ArrayList<>();
        boolean[] merged = new boolean[content.size()];

        for (int i = 0; i < content.size(); i++) {
            if (merged[i]) continue;

            if (content.get(i) instanceof ContentBlock.TableBlock tb) {
                ContentBlock.TableBlock current = tb;
                ColumnRegion currentCol = blockColumns.get(i);
                merged[i] = true;

                for (int j = i + 1; j < content.size(); j++) {
                    if (merged[j]) continue;
                    if (!(content.get(j) instanceof ContentBlock.TableBlock next)) break;

                    ColumnRegion nextCol = blockColumns.get(j);
                    if (nextCol == currentCol) break;
                    if (nextCol.y1() < currentCol.y0() - 5 || nextCol.y0() > currentCol.y1() + 5) break;
                    if (next.table().rows().size() != current.table().rows().size()) break;

                    current = new ContentBlock.TableBlock(mergeTableData(current.table(), next.table()));
                    merged[j] = true;
                }
                result.add(current);
            } else {
                merged[i] = true;
                result.add(content.get(i));
            }
        }
        return result;
    }

    /** Merge two tables by concatenating columns per row. */
    private TableData mergeTableData(TableData a, TableData b) {
        List<List<TableCell>> mergedRows = new ArrayList<>();
        for (int r = 0; r < a.rows().size(); r++) {
            List<TableCell> mergedRow = new ArrayList<>();
            mergedRow.addAll(a.rows().get(r));
            if (r < b.rows().size()) {
                mergedRow.addAll(b.rows().get(r));
            }
            mergedRows.add(mergedRow);
        }

        List<Float> mergedWidths = new ArrayList<>();
        mergedWidths.addAll(a.columnWidths());
        mergedWidths.addAll(b.columnWidths());

        return new TableData(mergedRows, mergedWidths);
    }
}
