package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ListDetector — detects list items by leading markers and marks paragraphs
 * with isListItem/isNumbered flags. Strips the marker from the text.
 */
public class ListDetector {

    private static final Pattern NUMBERED_PATTERN = Pattern.compile("^\\d+(\\.\\d+)*\\.?\\s");

    public List<Paragraph> detectLists(List<Paragraph> paragraphs) {
        // First pass: identify which paragraphs match the numbered pattern
        boolean[] isNumberedCandidate = new boolean[paragraphs.size()];
        for (int i = 0; i < paragraphs.size(); i++) {
            isNumberedCandidate[i] = matchesNumberedPattern(paragraphs.get(i));
        }

        // Second pass: only mark as numbered if >= 2 consecutive candidates
        List<Paragraph> result = new ArrayList<>();
        for (int i = 0; i < paragraphs.size(); i++) {
            Paragraph para = paragraphs.get(i);
            if (isNumberedCandidate[i]) {
                boolean hasConsecutive = (i > 0 && isNumberedCandidate[i - 1]) ||
                                         (i < paragraphs.size() - 1 && isNumberedCandidate[i + 1]);
                result.add(detectList(para, hasConsecutive));
            } else {
                result.add(detectList(para, false));
            }
        }
        return result;
    }

    private boolean matchesNumberedPattern(Paragraph para) {
        if (para.lines().isEmpty()) return false;
        StyledLine firstLine = para.lines().get(0);
        if (firstLine.fragments().isEmpty()) return false;
        String firstText = firstLine.fragments().get(0).text();
        if (firstText == null || firstText.isEmpty()) return false;
        return NUMBERED_PATTERN.matcher(firstText).find();
    }

    private Paragraph detectList(Paragraph para, boolean allowNumbered) {
        if (para.lines().isEmpty()) return para;

        StyledLine firstLine = para.lines().get(0);
        if (firstLine.fragments().isEmpty()) return para;

        String firstText = firstLine.fragments().get(0).text();
        if (firstText == null || firstText.isEmpty()) return para;

        // Check for bullet marker "•"
        if (firstText.startsWith("•")) {
            return markAsList(para, true, false, stripMarker(firstLine, "•"));
        }

        // Check for filled square bullet "■"
        if (firstText.startsWith("\u25A0")) {
            return markAsList(para, true, false, stripMarker(firstLine, "\u25A0"));
        }

        // Check for Webdings "<" glyph (bullet)
        if (firstText.startsWith("<")) {
            return markAsList(para, true, false, stripMarker(firstLine, "<"));
        }

        // Check for numbered list "N." or "N.N." — strip prefix to avoid duplication
        if (allowNumbered) {
            Matcher m = NUMBERED_PATTERN.matcher(firstText);
            if (m.find()) {
                String matched = m.group().strip();
                return markAsList(para, false, true, stripMarker(firstLine, matched));
            }
        }

        return para;
    }

    private StyledLine stripMarker(StyledLine line, String marker) {
        List<StyledFragment> frags = new ArrayList<>(line.fragments());
        if (!frags.isEmpty()) {
            StyledFragment first = frags.get(0);
            String text = first.text();
            if (text != null && text.startsWith(marker)) {
                String newText = text.substring(marker.length()).stripLeading();
                frags.set(0, new StyledFragment(
                        newText, first.fontName(), first.fontSize(),
                        first.bold(), first.italic(), first.color(),
                        first.x(), first.width()));
            }
        }
        return new StyledLine(frags, line.startX(), line.endX(), line.y());
    }

    private Paragraph markAsList(Paragraph para, boolean isBullet, boolean isNumbered,
                                  StyledLine modifiedFirstLine) {
        List<StyledLine> lines = new ArrayList<>();
        lines.add(modifiedFirstLine);
        for (int i = 1; i < para.lines().size(); i++) {
            lines.add(para.lines().get(i));
        }
        return new Paragraph(lines, para.alignment(), para.leftIndent(),
                isBullet || isNumbered, isNumbered);
    }
}
