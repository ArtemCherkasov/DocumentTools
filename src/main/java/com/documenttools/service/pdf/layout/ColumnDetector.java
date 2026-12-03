package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.Word;

import java.util.ArrayList;
import java.util.List;

/**
 * ColumnDetector — detects text columns using an XY-cut algorithm.
 * Projects word coverage onto the X-axis within a region; a vertical gap
 * (sparse X-band) wider than the threshold is a column boundary.
 * Full-width words are excluded from the X-histogram.
 * Y-cut is tried only at the top level to separate full-width titles from column areas.
 */
public class ColumnDetector {

    private static final float BIN_SIZE = 1.0f;
    private static final float MIN_GAP_FRACTION = 0.015f;
    private static final float SPARSITY_THRESHOLD = 0.02f;

    public List<ColumnRegion> detectColumns(List<Word> words, ColumnRegion region) {
        List<ColumnRegion> result = new ArrayList<>();
        splitRecursive(words, region, result, 0);
        result.sort((a, b) -> Float.compare(a.y0(), b.y0()) != 0
                ? Float.compare(a.y0(), b.y0())
                : Float.compare(a.x0(), b.x0()));
        return result;
    }

    private void splitRecursive(List<Word> words, ColumnRegion region, List<ColumnRegion> out, int depth) {
        List<Word> inRegion = filterWordsInRegion(words, region);
        if (inRegion.isEmpty()) {
            out.add(region);
            return;
        }

        // Try vertical cut (X-split)
        float minXGap = Math.max(region.width() * MIN_GAP_FRACTION, 8.0f);
        Float splitX = findVerticalGap(inRegion, region, minXGap);

        if (splitX != null) {
            splitRecursive(words, new ColumnRegion(region.x0(), splitX, region.y0(), region.y1()), out, depth + 1);
            splitRecursive(words, new ColumnRegion(splitX, region.x1(), region.y0(), region.y1()), out, depth + 1);
            return;
        }

        // Try horizontal cut (Y-split) only at top level to separate full-width titles from columns
        if (depth == 0) {
            float minYGap = Math.max(region.height() * 0.08f, 30.0f);
            Float splitY = findHorizontalGap(inRegion, region, minYGap);
            if (splitY != null) {
                splitRecursive(words, new ColumnRegion(region.x0(), region.x1(), region.y0(), splitY), out, depth + 1);
                splitRecursive(words, new ColumnRegion(region.x0(), region.x1(), splitY, region.y1()), out, depth + 1);
                return;
            }
        }

        out.add(region);
    }

    private Float findVerticalGap(List<Word> words, ColumnRegion region, float minGapWidth) {
        int numBins = (int) (region.width() / BIN_SIZE) + 1;
        if (numBins <= 1) return null;

        int[] binCount = new int[numBins];
        float regionWidth = region.width();
        for (Word w : words) {
            if (w.width() > regionWidth * 0.6f) continue;
            int startBin = Math.max(0, (int) ((w.x() - region.x0()) / BIN_SIZE));
            int endBin = Math.min(numBins - 1, (int) ((w.x() + w.width() - region.x0()) / BIN_SIZE));
            for (int b = startBin; b <= endBin; b++) binCount[b]++;
        }

        return findSparseBand(binCount, region.x0(), minGapWidth, numBins);
    }

    private Float findHorizontalGap(List<Word> words, ColumnRegion region, float minGapHeight) {
        int numBins = (int) (region.height() / BIN_SIZE) + 1;
        if (numBins <= 1) return null;

        int[] binCount = new int[numBins];
        for (Word w : words) {
            int startBin = Math.max(0, (int) ((w.y() - region.y0()) / BIN_SIZE));
            int endBin = Math.min(numBins - 1, (int) ((w.y() + w.height() - region.y0()) / BIN_SIZE));
            for (int b = startBin; b <= endBin; b++) binCount[b]++;
        }

        return findSparseBand(binCount, region.y0(), minGapHeight, numBins);
    }

    private Float findSparseBand(int[] binCount, float regionStart, float minGap, int numBins) {
        int maxCount = 0;
        for (int b = 0; b < numBins; b++) {
            if (binCount[b] > maxCount) maxCount = binCount[b];
        }
        if (maxCount == 0) return null;

        int sparseThreshold = Math.max(1, (int) (maxCount * SPARSITY_THRESHOLD));
        int edgeMargin = Math.max(1, numBins / 20);

        int bestGapStart = -1, bestGapLen = 0;
        int currentGapStart = -1, currentGapLen = 0;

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
        if (bestGapStart >= 0 && gapWidth >= minGap) {
            return regionStart + (bestGapStart + bestGapLen / 2.0f) * BIN_SIZE;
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
