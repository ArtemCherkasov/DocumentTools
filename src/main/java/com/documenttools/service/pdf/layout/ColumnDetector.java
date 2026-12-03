package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.Word;

import java.util.ArrayList;
import java.util.List;

/**
 * ColumnDetector — detects text columns using an XY-cut algorithm.
 * Projects word coverage onto the X-axis within a region; a vertical gap
 * (sparse X-band) wider than the threshold is a column boundary.
 * Recurses into sub-regions.
 */
public class ColumnDetector {

    private static final float BIN_SIZE = 1.0f;
    private static final float MIN_GAP_FRACTION = 0.015f;  // 1.5% of region width
    private static final float SPARSITY_THRESHOLD = 0.02f;  // 2% of max bin count

    public List<ColumnRegion> detectColumns(List<Word> words, ColumnRegion region) {
        List<ColumnRegion> result = new ArrayList<>();
        splitRecursive(words, region, result);
        result.sort((a, b) -> Float.compare(a.x0(), b.x0()));
        return result;
    }

    private void splitRecursive(List<Word> words, ColumnRegion region, List<ColumnRegion> out) {
        List<Word> inRegion = filterWordsInRegion(words, region);
        if (inRegion.isEmpty()) {
            out.add(region);
            return;
        }

        float minGapWidth = Math.max(region.width() * MIN_GAP_FRACTION, 8.0f);
        Float splitX = findVerticalGap(inRegion, region, minGapWidth);

        if (splitX == null) {
            out.add(region);
        } else {
            splitRecursive(words, new ColumnRegion(region.x0(), splitX, region.y0(), region.y1()), out);
            splitRecursive(words, new ColumnRegion(splitX, region.x1(), region.y0(), region.y1()), out);
        }
    }

    /**
     * Find a vertical gap (sparse X-band) in the region.
     * Builds an X-coverage histogram, finds the max count, then looks for
     * contiguous runs of bins with count < SPARSITY_THRESHOLD * maxCount.
     * Returns the X midpoint of the widest sparse run, or null if none found.
     */
    private Float findVerticalGap(List<Word> words, ColumnRegion region, float minGapWidth) {
        int numBins = (int) (region.width() / BIN_SIZE) + 1;
        if (numBins <= 1) return null;

        int[] binCount = new int[numBins];
        float regionWidth = region.width();
        for (Word w : words) {
            // Skip full-width words (titles/headers spanning both columns) — they fill all bins and mask gaps
            if (w.width() > regionWidth * 0.6f) continue;
            int startBin = Math.max(0, (int) ((w.x() - region.x0()) / BIN_SIZE));
            int endBin = Math.min(numBins - 1, (int) ((w.x() + w.width() - region.x0()) / BIN_SIZE));
            for (int b = startBin; b <= endBin; b++) {
                binCount[b]++;
            }
        }

        // Find max count (excluding bins near the edges which may be sparse naturally)
        int maxCount = 0;
        for (int b = 0; b < numBins; b++) {
            if (binCount[b] > maxCount) maxCount = binCount[b];
        }
        if (maxCount == 0) return null;

        int sparseThreshold = Math.max(1, (int) (maxCount * SPARSITY_THRESHOLD));

        // Find the widest contiguous run of sparse bins (count < threshold)
        // Only consider runs that are not at the very edges of the region
        int edgeMargin = Math.max(1, numBins / 20);  // 5% edge margin
        int bestGapStart = -1;
        int bestGapLen = 0;
        int currentGapStart = -1;
        int currentGapLen = 0;

        for (int b = edgeMargin; b < numBins - edgeMargin; b++) {
            if (binCount[b] < sparseThreshold) {
                if (currentGapStart == -1) currentGapStart = b;
                currentGapLen++;
            } else {
                if (currentGapLen > bestGapLen) {
                    bestGapLen = currentGapLen;
                    bestGapStart = currentGapStart;
                }
                currentGapStart = -1;
                currentGapLen = 0;
            }
        }
        if (currentGapLen > bestGapLen) {
            bestGapLen = currentGapLen;
            bestGapStart = currentGapStart;
        }

        float gapWidth = bestGapLen * BIN_SIZE;
        if (bestGapStart >= 0 && gapWidth >= minGapWidth) {
            float gapMidX = region.x0() + (bestGapStart + bestGapLen / 2.0f) * BIN_SIZE;
            return gapMidX;
        }

        return null;
    }

    private List<Word> filterWordsInRegion(List<Word> words, ColumnRegion region) {
        List<Word> result = new ArrayList<>();
        for (Word w : words) {
            if (w.x() >= region.x0() - 2 && w.x() + w.width() <= region.x1() + 2 &&
                w.y() >= region.y0() - 2 && w.y() + w.height() <= region.y1() + 2) {
                result.add(w);
            }
        }
        return result;
    }
}
