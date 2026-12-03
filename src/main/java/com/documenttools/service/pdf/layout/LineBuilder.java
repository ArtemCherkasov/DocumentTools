package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.Word;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * LineBuilder — clusters words into lines by baseline Y-coordinate within
 * a column, then merges adjacent words with identical style into fragments.
 */
public class LineBuilder {

    /**
     * Build styled lines from words within a column region.
     * Words with Y difference < 0.5 * fontSize are on the same line.
     * Lines are sorted top-to-bottom; words within a line left-to-right.
     */
    public List<StyledLine> buildLines(List<Word> words, ColumnRegion column) {
        if (words.isEmpty()) return Collections.emptyList();

        // Filter words to this column
        List<Word> colWords = new ArrayList<>();
        for (Word w : words) {
            if (w.x() >= column.x0() - 2 && w.x() + w.width() <= column.x1() + 2
                    && w.y() >= column.y0() - 2 && w.y() + w.height() <= column.y1() + 2) {
                colWords.add(w);
            }
        }
        if (colWords.isEmpty()) return Collections.emptyList();

        // Sort by Y, then X
        colWords.sort((a, b) -> {
            int cmp = Float.compare(a.y(), b.y());
            return cmp != 0 ? cmp : Float.compare(a.x(), b.x());
        });

        // Cluster into lines by Y
        List<List<Word>> lineGroups = new ArrayList<>();
        List<Word> currentLine = new ArrayList<>();
        float currentY = colWords.get(0).y();
        float currentHeight = colWords.get(0).height();

        for (Word w : colWords) {
            float tolerance = Math.max(3.0f, currentHeight * 0.5f);
            if (Math.abs(w.y() - currentY) > tolerance) {
                if (!currentLine.isEmpty()) {
                    lineGroups.add(currentLine);
                    currentLine = new ArrayList<>();
                }
                currentY = w.y();
                currentHeight = w.height();
            }
            currentLine.add(w);
        }
        if (!currentLine.isEmpty()) {
            lineGroups.add(currentLine);
        }

        // Build StyledLine from each group
        List<StyledLine> lines = new ArrayList<>();
        for (List<Word> group : lineGroups) {
            lines.add(buildLineFromWords(group));
        }
        return lines;
    }

    private StyledLine buildLineFromWords(List<Word> lineWords) {
        lineWords.sort((a, b) -> Float.compare(a.x(), b.x()));

        List<StyledFragment> fragments = new ArrayList<>();
        float startX = Float.MAX_VALUE;
        float endX = Float.MIN_VALUE;
        float y = 0;

        for (Word w : lineWords) {
            if (w.x() < startX) startX = w.x();
            if (w.x() + w.width() > endX) endX = w.x() + w.width();
            y = w.y();

            // Merge with previous fragment if same style and adjacent
            if (!fragments.isEmpty()) {
                StyledFragment prev = fragments.get(fragments.size() - 1);
                float prevEndX = prev.x() + prev.width();
                float gap = w.x() - prevEndX;
                boolean sameStyle =
                        prev.fontName().equals(w.rawFontName()) &&
                        Math.abs(prev.fontSize() - w.fontSize()) <= 2f &&
                        prev.bold() == w.bold() &&
                        prev.italic() == w.italic() &&
                        prev.color().equals(w.color());
                if (sameStyle && gap >= -1f && gap <= 3f) {
                    String mergedText = prev.text();
                    if (gap > 0.0f) mergedText += " ";
                    mergedText += w.text();
                    float mergedWidth = (w.x() + w.width()) - prev.x();
                    fragments.set(fragments.size() - 1, new StyledFragment(
                            mergedText, prev.fontName(), prev.fontSize(),
                            prev.bold(), prev.italic(), prev.color(),
                            prev.x(), mergedWidth));
                    continue;
                }
            }

            fragments.add(new StyledFragment(
                    w.text(), w.rawFontName(), w.fontSize(),
                    w.bold(), w.italic(), w.color(),
                    w.x(), w.width()));
        }

        fragments = normalizeFontSizes(fragments);
        return new StyledLine(fragments, startX, endX, y);
    }

    private List<StyledFragment> normalizeFontSizes(List<StyledFragment> fragments) {
        if (fragments.size() <= 1) return fragments;

        Map<Integer, Integer> sizeWeights = new HashMap<>();
        for (StyledFragment f : fragments) {
            int size = Math.round(f.fontSize());
            int weight = f.text() != null ? f.text().length() : 1;
            sizeWeights.merge(size, weight, Integer::sum);
        }
        int dominantSize = 12;
        int maxWeight = 0;
        for (var entry : sizeWeights.entrySet()) {
            if (entry.getValue() > maxWeight) {
                maxWeight = entry.getValue();
                dominantSize = entry.getKey();
            }
        }

        List<StyledFragment> normalized = new ArrayList<>(fragments.size());
        for (StyledFragment f : fragments) {
            float size = f.fontSize();
            if (Math.abs(size - dominantSize) <= 4f) {
                size = dominantSize;
            }
            normalized.add(new StyledFragment(
                    f.text(), f.fontName(), size,
                    f.bold(), f.italic(), f.color(),
                    f.x(), f.width()));
        }
        return normalized;
    }
}
