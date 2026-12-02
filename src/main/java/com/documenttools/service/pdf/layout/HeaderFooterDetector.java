package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.HeaderFooterBand;
import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.Word;

import java.util.ArrayList;
import java.util.List;

/**
 * HeaderFooterDetector — detects repeating header/footer bands across pages
 * by comparing text in the top and bottom strips.
 */
public class HeaderFooterDetector {

    private static final float HEADER_STRIP_HEIGHT = 50.0f;
    private static final float FOOTER_STRIP_HEIGHT = 50.0f;
    private static final float TEXT_SIMILARITY_THRESHOLD = 0.6f;

    private final LineBuilder lineBuilder = new LineBuilder();

    /**
     * Detect header/footer bands across all pages.
     * Returns bands with their page ranges.
     */
    public List<HeaderFooterBand> detect(List<Word> allWords, int pageCount,
                                          PageMargins margins, float pageHeight) {
        List<HeaderFooterBand> bands = new ArrayList<>();

        // For each page, extract header and footer text
        List<List<StyledLine>> pageHeaders = new ArrayList<>();
        List<List<StyledLine>> pageFooters = new ArrayList<>();

        for (int i = 0; i < pageCount; i++) {
            final int pi = i;
            List<Word> pageWords = allWords.stream()
                    .filter(w -> w.pageIndex() == pi)
                    .toList();

            // Header strip: top of page (Y 0 to HEADER_STRIP_HEIGHT in top-down coords)
            List<Word> headerWords = pageWords.stream()
                    .filter(w -> w.y() < HEADER_STRIP_HEIGHT)
                    .toList();
            ColumnRegion headerRegion = new ColumnRegion(margins.left(), margins.right(), 0, HEADER_STRIP_HEIGHT);
            pageHeaders.add(lineBuilder.buildLines(headerWords, headerRegion));

            // Footer strip: bottom of page
            float footerStart = pageHeight - FOOTER_STRIP_HEIGHT;
            List<Word> footerWords = pageWords.stream()
                    .filter(w -> w.y() > footerStart)
                    .toList();
            ColumnRegion footerRegion = new ColumnRegion(margins.left(), margins.right(), footerStart, pageHeight);
            pageFooters.add(lineBuilder.buildLines(footerWords, footerRegion));
        }

        // Group pages by similar header text
        bands.addAll(groupBands(pageHeaders, pageCount, true));
        bands.addAll(groupBands(pageFooters, pageCount, false));

        return bands;
    }

    /**
     * Group consecutive pages with similar text into bands.
     */
    private List<HeaderFooterBand> groupBands(List<List<StyledLine>> pageStrips,
                                               int pageCount, boolean isHeader) {
        List<HeaderFooterBand> bands = new ArrayList<>();
        if (pageStrips.isEmpty()) return bands;

        int startPage = 0;
        for (int i = 1; i <= pageCount; i++) {
            boolean similar = false;
            if (i < pageCount) {
                similar = isTextSimilar(pageStrips.get(startPage), pageStrips.get(i));
            }

            if (!similar || i == pageCount) {
                // End of a group
                if (i - startPage >= 2 && !pageStrips.get(startPage).isEmpty()) {
                    // Only create a band if it repeats on >= 2 pages
                    bands.add(new HeaderFooterBand(startPage, i - 1, isHeader,
                            pageStrips.get(startPage)));
                }
                startPage = i;
            }
        }
        return bands;
    }

    /**
     * Compare two lists of styled lines for text similarity.
     * Allows differences in numbers (page numbers, dates).
     */
    private boolean isTextSimilar(List<StyledLine> a, List<StyledLine> b) {
        if (a.isEmpty() && b.isEmpty()) return true;
        if (a.isEmpty() || b.isEmpty()) return false;

        String textA = normalizeText(a);
        String textB = normalizeText(b);

        if (textA.isEmpty() && textB.isEmpty()) return true;
        if (textA.isEmpty() || textB.isEmpty()) return false;

        // Simple similarity: character-level LCS ratio
        double sim = stringSimilarity(textA, textB);
        return sim >= TEXT_SIMILARITY_THRESHOLD;
    }

    private String normalizeText(List<StyledLine> lines) {
        StringBuilder sb = new StringBuilder();
        for (StyledLine line : lines) {
            for (StyledFragment f : line.fragments()) {
                sb.append(f.text());
            }
        }
        // Replace digits with # to normalize page numbers
        return sb.toString().replaceAll("\\d", "#").trim();
    }

    private double stringSimilarity(String a, String b) {
        if (a.isEmpty() && b.isEmpty()) return 1.0;
        int maxLen = Math.max(a.length(), b.length());
        if (maxLen == 0) return 1.0;
        int lcs = lcsLength(a, b);
        return (double) lcs / maxLen;
    }

    private int lcsLength(String a, String b) {
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] curr = new int[m + 1];
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                if (a.charAt(i - 1) == b.charAt(j - 1)) {
                    curr[j] = prev[j - 1] + 1;
                } else {
                    curr[j] = Math.max(prev[j], curr[j - 1]);
                }
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[m];
    }

    /**
     * Check if a word falls within any header/footer band's Y range.
     */
    public static boolean isInBand(Word word, List<HeaderFooterBand> bands, float pageHeight) {
        for (HeaderFooterBand band : bands) {
            if (word.pageIndex() < band.startPage() || word.pageIndex() > band.endPage()) continue;
            if (band.isHeader() && word.y() < HEADER_STRIP_HEIGHT) return true;
            if (!band.isHeader() && word.y() > pageHeight - FOOTER_STRIP_HEIGHT) return true;
        }
        return false;
    }
}
