package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TextAlignment;
import com.documenttools.service.pdf.layout.ListDetector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ParagraphMerger — merges consecutive lines into logical paragraphs.
 * Uses gap size, sentence terminators, and indent changes as break signals.
 */
public class ParagraphMerger {

    private static final String SENTENCE_TERMINATORS = ".;:?!";

    public List<Paragraph> merge(List<StyledLine> lines, ColumnRegion column) {
        if (lines.isEmpty()) return List.of();

        float naturalSpacing = computeModalSpacing(lines);
        float breakThreshold = naturalSpacing * 1.6f;

        List<Paragraph> paragraphs = new ArrayList<>();
        List<StyledLine> currentPar = new ArrayList<>();
        float prevY = lines.get(0).y();
        float prevStartX = lines.get(0).startX();

        for (StyledLine line : lines) {
            if (currentPar.isEmpty()) {
                currentPar.add(line);
                prevY = line.y();
                prevStartX = line.startX();
                continue;
            }

            float gap = line.y() - prevY;
            float indentChange = Math.abs(line.startX() - prevStartX);
            boolean endsWithTerminator = endsWithTerminator(currentPar.get(currentPar.size() - 1));

            // Paragraph break conditions (any one triggers a break):
            // 1. Gap significantly larger than normal spacing
            boolean bigGap = gap > breakThreshold;
            // 2. Previous line ends with sentence terminator AND gap is not minimal
            boolean terminatorBreak = endsWithTerminator && gap > naturalSpacing * 0.8f;
            // 3. Significant indent change (different section/item)
            boolean indentBreak = indentChange > 15.0f && gap > naturalSpacing * 0.8f;
            // 4. Current line starts with a list-marker glyph → new list item
            boolean markerStart = startsWithMarker(line);

            if (bigGap || terminatorBreak || indentBreak || markerStart) {
                paragraphs.add(buildParagraph(currentPar, column));
                currentPar = new ArrayList<>();
            }
            currentPar.add(line);
            prevY = line.y();
            prevStartX = line.startX();
        }

        if (!currentPar.isEmpty()) {
            paragraphs.add(buildParagraph(currentPar, column));
        }

        return paragraphs;
    }

    private float computeModalSpacing(List<StyledLine> lines) {
        if (lines.size() < 2) return 14.0f;

        Map<Integer, Integer> gapHist = new HashMap<>();
        for (int i = 1; i < lines.size(); i++) {
            float gap = lines.get(i).y() - lines.get(i - 1).y();
            if (gap > 0 && gap < 100) {
                int bin = Math.round(gap);
                gapHist.merge(bin, 1, Integer::sum);
            }
        }

        int modalBin = 14;
        int maxCount = 0;
        for (var entry : gapHist.entrySet()) {
            if (entry.getValue() > maxCount) {
                maxCount = entry.getValue();
                modalBin = entry.getKey();
            }
        }
        return modalBin;
    }

    private Paragraph buildParagraph(List<StyledLine> lines, ColumnRegion column) {
        TextAlignment alignment = detectAlignment(lines, column);
        float leftIndent = Math.max(0, lines.get(0).startX() - column.x0());
        return new Paragraph(lines, alignment, leftIndent, false, false);
    }

    private TextAlignment detectAlignment(List<StyledLine> lines, ColumnRegion column) {
        if (lines.size() == 1) {
            StyledLine line = lines.get(0);
            float leftGap = line.startX() - column.x0();
            float rightGap = column.x1() - line.endX();
            if (Math.abs(leftGap - rightGap) < 5.0f && leftGap > 5.0f) {
                return TextAlignment.CENTER;
            }
            if (rightGap < 3.0f && leftGap > 3.0f) {
                return TextAlignment.RIGHT;
            }
            return TextAlignment.LEFT;
        }

        boolean rightAligned = true;
        float refRight = lines.get(0).endX();
        for (StyledLine l : lines) {
            if (Math.abs(l.endX() - refRight) > 5.0f) {
                rightAligned = false;
                break;
            }
        }
        boolean leftAligned = true;
        float refLeft = lines.get(0).startX();
        for (StyledLine l : lines) {
            if (Math.abs(l.startX() - refLeft) > 5.0f) {
                leftAligned = false;
                break;
            }
        }

        if (leftAligned && rightAligned && lines.size() > 1) {
            return TextAlignment.JUSTIFY;
        }
        return TextAlignment.LEFT;
    }

    private boolean startsWithMarker(StyledLine line) {
        for (StyledFragment f : line.fragments()) {
            String t = f.text();
            if (t != null && !t.isEmpty()) {
                return ListDetector.stripLeadingMarker(t) != null;
            }
        }
        return false;
    }

    private boolean endsWithTerminator(StyledLine line) {
        if (line.fragments().isEmpty()) return false;
        StyledFragment last = line.fragments().get(line.fragments().size() - 1);
        String text = last.text();
        if (text == null || text.isEmpty()) return false;
        char lastChar = text.charAt(text.length() - 1);
        return SENTENCE_TERMINATORS.indexOf(lastChar) >= 0;
    }
}
