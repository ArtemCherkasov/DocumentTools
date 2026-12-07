package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.LineBasedTableDetector;
import com.documenttools.service.pdf.TableInferrer;
import com.documenttools.service.pdf.model.AnalyzedPage;
import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.HeaderFooterBand;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.PageSegments;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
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
    private final TableInferrer tableInferrer;
    private final LineBasedTableDetector lineBasedDetector = new LineBasedTableDetector();
    private final ListDetector listDetector = new ListDetector();

    public PageLayoutAnalyzer() {
        this(true);
    }

    public PageLayoutAnalyzer(boolean matchEtalon) {
        this.tableInferrer = new TableInferrer(matchEtalon);
    }

    public List<AnalyzedPage> analyze(List<Word> allWords, PDDocument pdf) {
        return analyze(allWords, pdf, null);
    }

    public List<AnalyzedPage> analyze(List<Word> allWords, PDDocument pdf,
                                       List<PageSegments> pageSegments) {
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

            PageSegments segments = (pageSegments != null && i < pageSegments.size())
                    ? pageSegments.get(i) : PageSegments.empty(i);

            AnalyzedPage page = analyzePage(i, contentWords, margins, pageWidth, pageHeight,
                    headerLines, footerLines, segments);
            pages.add(page);
        }
        return pages;
    }

    private AnalyzedPage analyzePage(int pageIndex, List<Word> pageWords,
                                      PageMargins margins, float pageWidth, float pageHeight,
                                      List<StyledLine> headerLines, List<StyledLine> footerLines,
                                      PageSegments segments) {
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
            if (segments != null && segments.hasTableLines()
                    && LineBasedTableDetector.maxTableCols(blocks) == 0) {
                List<ContentBlock> lineBased = lineBasedDetector.detectTables(segments, lines, col);
                if (lineBased != null && LineBasedTableDetector.maxTableCols(lineBased) > 0) {
                    blocks = mergeTextAndLineBased(blocks, lineBased);
                }
            }
            blocks = MarkerSplitter.splitBlocksAtMidMarkers(blocks);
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

    private static final float MERGE_Y_TOLERANCE = 3.0f;

    /**
     * Merge text-branch blocks with line-based blocks: preserve text-branch
     * ParagraphBlocks that appear BEFORE the first table (header text that
     * falls inside the table region but isn't part of the columnar structure).
     * All line-based blocks are kept as-is.
     */
    private List<ContentBlock> mergeTextAndLineBased(List<ContentBlock> textBlocks,
                                                      List<ContentBlock> lineBased) {
        // Find Y of the first table in line-based blocks
        float firstTableY = Float.MAX_VALUE;
        for (ContentBlock b : lineBased) {
            if (b instanceof ContentBlock.TableBlock) {
                firstTableY = Math.min(firstTableY, blockY(b));
            }
        }

        List<ContentBlock> result = new ArrayList<>();

        // Keep text-branch ParagraphBlocks BEFORE the first table only
        for (ContentBlock b : textBlocks) {
            if (b instanceof ContentBlock.ParagraphBlock) {
                float y = blockY(b);
                if (y < firstTableY - MERGE_Y_TOLERANCE) {
                    result.add(b);
                }
            }
        }

        // Keep all line-based blocks
        result.addAll(lineBased);

        // Sort by Y position
        result.sort((a, b) -> Float.compare(blockY(a), blockY(b)));

        return result;
    }

    private float blockY(ContentBlock b) {
        if (b instanceof ContentBlock.ParagraphBlock pb) {
            List<StyledLine> lines = pb.paragraph().lines();
            return lines.isEmpty() ? 0 : lines.get(0).y();
        } else if (b instanceof ContentBlock.TableBlock tb) {
            float yMin = Float.MAX_VALUE;
            for (List<TableCell> row : tb.table().rows()) {
                for (TableCell cell : row) {
                    yMin = Math.min(yMin, cell.y());
                }
            }
            return yMin == Float.MAX_VALUE ? 0 : yMin;
        }
        return 0;
    }

    private List<float[]> tableYRanges(List<ContentBlock> blocks) {
        List<float[]> ranges = new ArrayList<>();
        for (ContentBlock b : blocks) {
            if (b instanceof ContentBlock.TableBlock tb) {
                float yMin = Float.MAX_VALUE, yMax = Float.MIN_VALUE;
                for (List<TableCell> row : tb.table().rows()) {
                    for (TableCell cell : row) {
                        yMin = Math.min(yMin, cell.y());
                        yMax = Math.max(yMax, cell.y());
                    }
                }
                if (yMin < yMax) {
                    ranges.add(new float[]{yMin - MERGE_Y_TOLERANCE, yMax + MERGE_Y_TOLERANCE});
                }
            }
        }
        return ranges;
    }

    private boolean isInsideAnyRange(float y, List<float[]> ranges) {
        for (float[] r : ranges) {
            if (y >= r[0] && y <= r[1]) return true;
        }
        return false;
    }

}
