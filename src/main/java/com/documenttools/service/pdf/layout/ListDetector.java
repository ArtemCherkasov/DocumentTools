package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ListDetector — detects list items by leading markers and marks paragraphs
 * with isListItem/isNumbered flags. Strips the marker from the text.
 */
public class ListDetector {

    private static final Pattern NUMBERED_PATTERN = Pattern.compile("^\\d+(\\.\\d+)*\\.?\\s");

    public List<Paragraph> detectLists(List<Paragraph> paragraphs) {
        List<Paragraph> result = new ArrayList<>();
        for (Paragraph para : paragraphs) {
            result.add(detectList(para));
        }
        return result;
    }

    private Paragraph detectList(Paragraph para) {
        if (para.lines().isEmpty()) return para;

        StyledLine firstLine = para.lines().get(0);
        if (firstLine.fragments().isEmpty()) return para;

        String firstText = firstLine.fragments().get(0).text();
        if (firstText == null || firstText.isEmpty()) return para;

        // Check for bullet marker "•"
        if (firstText.startsWith("•")) {
            return markAsList(para, true, false, stripMarker(firstLine, "•"));
        }

        // Check for Webdings "<" glyph (bullet)
        if (firstText.startsWith("<") && firstText.length() > 1) {
            return markAsList(para, true, false, stripMarker(firstLine, "<"));
        }

        // Check for numbered list "N." or "N.N."
        if (NUMBERED_PATTERN.matcher(firstText).find()) {
            return markAsList(para, false, true, para.lines());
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
                                  List<StyledLine> lines) {
        return new Paragraph(lines, para.alignment(), para.leftIndent(),
                isBullet || isNumbered, isNumbered);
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
