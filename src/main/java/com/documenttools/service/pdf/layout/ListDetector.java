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
        boolean[] isNumberedCandidate = new boolean[paragraphs.size()];
        for (int i = 0; i < paragraphs.size(); i++) {
            isNumberedCandidate[i] = matchesNumberedPattern(paragraphs.get(i));
        }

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

        if (firstText.startsWith("•")) {
            return markAsList(para, true, false, stripMarker(firstLine, "•"), "", 0);
        }
        if (firstText.startsWith("\u25A0")) {
            return markAsList(para, true, false, stripMarker(firstLine, "\u25A0"), "", 0);
        }
        if (firstText.startsWith("<")) {
            return markAsList(para, true, false, stripMarker(firstLine, "<"), "", 0);
        }

        if (allowNumbered) {
            Matcher m = NUMBERED_PATTERN.matcher(firstText);
            if (m.find()) {
                String matched = m.group().strip();
                // Parse prefix and start number from matched string like "15.1.12"
                String numPart = matched.replaceAll("[.\\s]+$", ""); // strip trailing dot/space
                String[] segments = numPart.split("\\.");
                String prefix = "";
                int start = 1;
                if (segments.length > 1) {
                    StringBuilder pb = new StringBuilder();
                    for (int s = 0; s < segments.length - 1; s++) {
                        if (s > 0) pb.append(".");
                        pb.append(segments[s]);
                    }
                    pb.append(".");
                    prefix = pb.toString();
                    start = Integer.parseInt(segments[segments.length - 1]);
                } else if (segments.length == 1 && !segments[0].isEmpty()) {
                    start = Integer.parseInt(segments[0]);
                }
                return markAsList(para, false, true, stripMarker(firstLine, matched), prefix, start);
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
                                  StyledLine modifiedFirstLine, String numberPrefix, int numberStart) {
        List<StyledLine> lines = new ArrayList<>();
        lines.add(modifiedFirstLine);
        for (int i = 1; i < para.lines().size(); i++) {
            lines.add(para.lines().get(i));
        }
        return new Paragraph(lines, para.alignment(), para.leftIndent(),
                isBullet || isNumbered, isNumbered, numberPrefix, numberStart);
    }
}
