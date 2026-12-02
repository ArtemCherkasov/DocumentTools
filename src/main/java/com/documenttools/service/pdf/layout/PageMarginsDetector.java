package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.PageMargins;
import com.documenttools.service.pdf.model.Word;

import java.util.List;

/**
 * PageMarginsDetector — detects page margins by finding the typical left/right
 * text boundaries across all pages. Top/bottom span the full page in Phase 1
 * (header/footer subtraction is Phase 2).
 */
public class PageMarginsDetector {

    public PageMargins detect(List<Word> allWords, float pageWidth, float pageHeight) {
        if (allWords.isEmpty()) {
            return new PageMargins(0, pageWidth, 0, pageHeight);
        }

        // Left margin: 5th percentile of word X (ignores outliers)
        // Right margin: 95th percentile of word right edge
        List<Float> leftEdges = new java.util.ArrayList<>();
        List<Float> rightEdges = new java.util.ArrayList<>();
        for (Word w : allWords) {
            leftEdges.add(w.x());
            rightEdges.add(w.x() + w.width());
        }
        leftEdges.sort(Float::compare);
        rightEdges.sort(Float::compare);

        int n = leftEdges.size();
        float left = leftEdges.get(Math.max(0, (int) (n * 0.01)));
        float right = rightEdges.get(Math.min(n - 1, (int) (n * 0.99)));

        // Full page height for Phase 1
        return new PageMargins(left, right, 0, pageHeight);
    }
}
