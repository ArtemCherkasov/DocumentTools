package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Result of detecting a list marker in table-cell text. */


/**
 * ListDetector — detects list items by leading markers and marks paragraphs
 * with isListItem/isNumbered flags. Strips the marker from the text.
 */
public class ListDetector {

    private static final Pattern NUMBERED_PATTERN = Pattern.compile("^\\d+(\\.\\d+)*[.)]?\\s");
    private static final Pattern CYRILLIC_LETTER_PATTERN = Pattern.compile("^[\u0430-\u044F\u0451\u0410-\u042F\u0401][.)]\\s");
    private static final Pattern NUMBERED_ANYWHERE = Pattern.compile("\\d+(\\.\\d+)*[.)]?\\s");

    // Markers safe to detect via startsWith (including with leading whitespace)
    private static final String[] STARTS_WITH_MARKERS = {
        "\u2022",  // •
        "\u25A0",  // ■
        "\u2023",  // ‣
        "\u00B7",  // ·
        "\u25CB",  // ○
        "<",       // Webdings arrow
    };
    // Markers that should only match as a standalone short fragment
    private static final String[] STANDALONE_ONLY_MARKERS = {
        "V",       // checkmark glyph (Webdings/Wingdings)
    };
    // Combined list for standalone fragment checks
    private static final String[] ALL_MARKERS;
    static {
        ALL_MARKERS = new String[STARTS_WITH_MARKERS.length + STANDALONE_ONLY_MARKERS.length];
        System.arraycopy(STARTS_WITH_MARKERS, 0, ALL_MARKERS, 0, STARTS_WITH_MARKERS.length);
        System.arraycopy(STANDALONE_ONLY_MARKERS, 0, ALL_MARKERS, STARTS_WITH_MARKERS.length, STANDALONE_ONLY_MARKERS.length);
    }

    /**
     * Static helper: detect a leading list-marker glyph in text and return
     * the text with the marker stripped, or null if no marker is found.
     * Used by DocxAssembler for table-cell marker detection.
     */
    /**
     * Extended marker detection for table cells: detects bullet, numbered,
     * and Cyrillic-letter markers. Returns the stripped text plus numbering
     * metadata (prefix, start, isNumbered), or null if no marker is found.
     */
    public static CellMarkerResult detectCellMarker(String text) {
        if (text == null || text.isEmpty()) return null;
        String stripped = text.stripLeading();

        // Table-cell-only markers
        if (stripped.startsWith("\u00AB")) {
            return new CellMarkerResult(stripped.substring(1).stripLeading(), false, "", 0);
        }
        // Bullet markers (startsWith)
        for (String marker : STARTS_WITH_MARKERS) {
            if (stripped.startsWith(marker)) {
                return new CellMarkerResult(stripped.substring(marker.length()).stripLeading(), false, "", 0);
            }
        }
        // Standalone-only markers
        for (String marker : STANDALONE_ONLY_MARKERS) {
            if (stripped.equals(marker)) {
                return new CellMarkerResult("", false, "", 0);
            }
        }
        // Numbered markers: "1. ", "15.1. ", "3) "
        // Guard against false positives in table cells: dates, large numbers,
        // leading zeros, short remainders, "№" prefix, or digit-only remainders.
        if (stripped.startsWith("\u2116") || stripped.startsWith("No.") || stripped.startsWith("No\u00A0")) {
            return null;
        }
        Matcher numM = NUMBERED_PATTERN.matcher(stripped);
        if (numM.find()) {
            String matched = numM.group().strip();
            // In table cells, require a separator (.) or ) after the number.
            // Bare "1 text" / "2 text" is data, not a list marker.
            char lastChar = matched.charAt(matched.length() - 1);
            if (lastChar != '.' && lastChar != ')') {
                return null;
            }
            String numPart = matched.replaceAll("[.)\\s]+$", "");
            String[] segments = numPart.split("\\.");
            boolean validNumber = segments.length <= 4;
            for (String seg : segments) {
                if (seg.isEmpty() || seg.length() > 3
                        || (seg.length() > 1 && seg.charAt(0) == '0')) {
                    validNumber = false;
                    break;
                }
            }
            String remainder = stripped.substring(numM.end()).stripLeading();
            // Guard: long cell text (>200 chars) is data, not a list item
            if (stripped.length() > 200) return null;
            // Guard: if remainder contains newline and text after it also starts
            // with a numbered pattern, this is multi-row data, not a list
            if (remainder.contains("\n")) {
                String afterNewline = remainder.substring(remainder.indexOf('\n') + 1).stripLeading();
                if (NUMBERED_PATTERN.matcher(afterNewline).find()) return null;
            }
            if (validNumber && remainder.length() >= 4) {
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
                if (start <= 20) {
                    boolean remainderHasLetter = false;
                    for (int ci = 0; ci < remainder.length(); ci++) {
                        if (Character.isLetter(remainder.charAt(ci))) {
                            remainderHasLetter = true;
                            break;
                        }
                    }
                    if (!remainderHasLetter) return null;
                    // Guard: if remainder contains another numbered pattern or
                    // bullet marker, this is a multi-item cell — don't strip.
                    if (NUMBERED_ANYWHERE.matcher(remainder).find()
                            || containsBulletMarker(remainder)) {
                        return null;
                    }
                    return new CellMarkerResult(remainder, true, prefix, start);
                }
            }
        }
        // Cyrillic letter markers: "а) ", "б) "
        Matcher cyrM = CYRILLIC_LETTER_PATTERN.matcher(stripped);
        if (cyrM.find()) {
            String remainder = stripped.substring(cyrM.end()).stripLeading();
            return new CellMarkerResult(remainder, true, "@letter", 1);
        }
        return null;
    }

    /** Check if text contains any bullet marker glyph. */
    private static boolean containsBulletMarker(String text) {
        if (text == null || text.isEmpty()) return false;
        for (String marker : STARTS_WITH_MARKERS) {
            if (text.contains(marker)) return true;
        }
        return false;
    }

    /**
     * Static helper: detect a leading list-marker glyph in text and return
     * the text with the marker stripped, or null if no marker is found.
     * Used by DocxAssembler for table-cell marker detection.
     */
    public static String stripLeadingMarker(String text) {
        if (text == null || text.isEmpty()) return null;
        String stripped = text.stripLeading();
        // Table-cell-only markers (not used in paragraph list detection)
        if (stripped.startsWith("\u00AB")) {
            return stripped.substring(1).stripLeading();
        }
        for (String marker : STARTS_WITH_MARKERS) {
            if (stripped.startsWith(marker)) {
                return stripped.substring(marker.length()).stripLeading();
            }
        }
        // Standalone-only markers: match only if entire stripped text is the marker
        for (String marker : STANDALONE_ONLY_MARKERS) {
            if (stripped.equals(marker)) {
                return "";
            }
        }
        return null;
    }

    public record CellMarkerResult(String strippedText, boolean isNumbered,
                                    String prefix, int start) {}

    public List<Paragraph> detectLists(List<Paragraph> paragraphs) {
        boolean[] isNumberedCandidate = new boolean[paragraphs.size()];
        for (int i = 0; i < paragraphs.size(); i++) {
            isNumberedCandidate[i] = matchesNumberedPattern(paragraphs.get(i));
        }

        List<Paragraph> result = new ArrayList<>();
        for (int i = 0; i < paragraphs.size(); i++) {
            Paragraph para = paragraphs.get(i);
            if (isNumberedCandidate[i]) {
                boolean hasConsecutive = false;
                for (int w = 1; w <= 8 && !hasConsecutive; w++) {
                    if (i - w >= 0 && isNumberedCandidate[i - w]) hasConsecutive = true;
                    if (i + w < paragraphs.size() && isNumberedCandidate[i + w]) hasConsecutive = true;
                }
                boolean isMultiLevel = isMultiLevelNumbered(para);
                result.add(detectList(para, hasConsecutive || isMultiLevel));
            } else {
                result.add(detectList(para, false));
            }
        }
        return result;
    }

    /**
     * Check if the paragraph starts with a multi-level numbered pattern
     * like "15.1." or "4.1." (has at least one dot-separated level prefix).
     */
    private String combinedFirstLineText(Paragraph para) {
        if (para.lines().isEmpty()) return "";
        StyledLine firstLine = para.lines().get(0);
        StringBuilder sb = new StringBuilder();
        StyledFragment prevFrag = null;
        for (StyledFragment f : firstLine.fragments()) {
            if (f.text() == null || f.text().isEmpty()) continue;
            if (prevFrag != null) {
                float prevEndX = prevFrag.x() + prevFrag.width();
                float gap = f.x() - prevEndX;
                if (gap > 1.5f) {
                    int numSpaces = Math.max(1, (int) Math.round(gap / 3.5f));
                    sb.append(" ".repeat(numSpaces));
                }
            }
            sb.append(f.text());
            prevFrag = f;
        }
        return sb.toString().stripLeading();
    }

    private boolean isMultiLevelNumbered(Paragraph para) {
        String combined = combinedFirstLineText(para);
        if (combined.isEmpty()) return false;
        Matcher m = NUMBERED_PATTERN.matcher(combined);
        if (m.find()) {
            String matched = m.group().strip();
            String numPart = matched.replaceAll("[.)\\s]+$", "");
            return numPart.contains(".");
        }
        return false;
    }

    private boolean matchesNumberedPattern(Paragraph para) {
        String combined = combinedFirstLineText(para);
        if (combined.isEmpty()) return false;
        return NUMBERED_PATTERN.matcher(combined).find()
            || CYRILLIC_LETTER_PATTERN.matcher(combined).find();
    }

    private Paragraph detectList(Paragraph para, boolean allowNumbered) {
        if (para.lines().isEmpty()) return para;

        StyledLine firstLine = para.lines().get(0);
        if (firstLine.fragments().isEmpty()) return para;

        // Find the first non-empty fragment (skip leading empty fragments)
        int firstFragIdx = -1;
        for (int fi = 0; fi < firstLine.fragments().size(); fi++) {
            String t = firstLine.fragments().get(fi).text();
            if (t != null && !t.isEmpty()) {
                firstFragIdx = fi;
                break;
            }
        }
        if (firstFragIdx < 0) return para;

        String firstText = firstLine.fragments().get(firstFragIdx).text();
        String trimmedText = firstText.stripLeading();

        // Font-independent glyph detection: startsWith markers
        for (String marker : STARTS_WITH_MARKERS) {
            if (trimmedText.startsWith(marker)) {
                String remainder = trimmedText.substring(marker.length()).stripLeading();
                if (!remainder.isEmpty() || firstLine.fragments().size() > firstFragIdx + 1
                        || para.lines().size() > 1) {
                    return markAsList(para, true, false, stripMarkerAtIndex(firstLine, firstFragIdx, marker), "", 0);
                }
            }
        }

        // Standalone marker fragment: fragment is just the marker glyph,
        // text content is in subsequent fragments
        String firstStripped = firstText.strip();
        for (String marker : ALL_MARKERS) {
            if (firstStripped.equals(marker)
                    && (firstLine.fragments().size() > firstFragIdx + 1 || para.lines().size() > 1)) {
                return markAsList(para, true, false, removeFragmentAtIndex(firstLine, firstFragIdx), "", 0);
            }
        }

        // Fallback: scan all lines and all fragments for a leading marker
        Paragraph markerPara = scanAllLinesForMarker(para);
        if (markerPara != null) return markerPara;

        if (allowNumbered) {
            String combined = combinedFirstLineText(para);
            if (!combined.isEmpty()) {
                // Cyrillic letter list: "а) text", "б) text"
                Matcher clm = CYRILLIC_LETTER_PATTERN.matcher(combined);
                if (clm.find()) {
                    String matched = clm.group().strip();
                    StyledLine stripped = stripMarkerFromLineStart(firstLine, matched);
                    if (stripped != null) {
                        return markAsList(para, false, true, stripped, "@letter", 1);
                    }
                }

                Matcher m = NUMBERED_PATTERN.matcher(combined);
                if (m.find()) {
                    String matched = m.group().strip();
                    String numPart = matched.replaceAll("[.)\\s]+$", "");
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
                    StyledLine stripped = stripMarkerFromLineStart(firstLine, matched);
                    if (stripped != null) {
                        return markAsList(para, false, true, stripped, prefix, start);
                    }
                    return markAsList(para, false, true, stripMarkerAtIndex(firstLine, firstFragIdx, matched), prefix, start);
                }
            }
        }

        return para;
    }

    /**
     * Scan all lines and all fragments for a leading marker glyph.
     * If found, strip it and mark the paragraph as a bullet list item.
     * Returns null if no marker is found.
     */
    private Paragraph scanAllLinesForMarker(Paragraph para) {
        for (int li = 0; li < para.lines().size(); li++) {
            StyledLine line = para.lines().get(li);
            for (int fi = 0; fi < line.fragments().size(); fi++) {
                StyledFragment frag = line.fragments().get(fi);
                String text = frag.text();
                if (text == null || text.isEmpty()) continue;
                String trimmed = text.stripLeading();
                for (String marker : STARTS_WITH_MARKERS) {
                    if (trimmed.startsWith(marker)) {
                        String remainder = trimmed.substring(marker.length()).stripLeading();
                        if (!remainder.isEmpty() || line.fragments().size() > fi + 1) {
                            return markAsListReplacingLine(para, li, stripMarkerAtIndex(line, fi, marker));
                        }
                        // Marker-only fragment: strip it even if nothing else follows
                        if (remainder.isEmpty()) {
                            return markAsListReplacingLine(para, li, stripMarkerAtIndex(line, fi, marker));
                        }
                    }
                }
                String stripped = text.strip();
                for (String marker : ALL_MARKERS) {
                    if (stripped.equals(marker)
                            && (line.fragments().size() > fi + 1 || li < para.lines().size() - 1)) {
                        return markAsListReplacingLine(para, li, removeFragmentAtIndex(line, fi));
                    }
                }
            }
        }
        return null;
    }

    /**
     * Strip a marker from the start of a line, handling markers that span
     * multiple fragments (e.g., "1." in one fragment, " text" in another).
     * Returns null if the marker doesn't match.
     */
    private StyledLine stripMarkerFromLineStart(StyledLine line, String marker) {
        List<StyledFragment> frags = new ArrayList<>(line.fragments());
        // Build combined text with inter-fragment spaces (same logic as renderParagraph)
        StringBuilder rawCombined = new StringBuilder();
        StyledFragment prevFrag = null;
        for (StyledFragment f : frags) {
            if (f.text() == null || f.text().isEmpty()) continue;
            if (prevFrag != null) {
                float prevEndX = prevFrag.x() + prevFrag.width();
                float gap = f.x() - prevEndX;
                if (gap > 1.5f) {
                    int numSpaces = Math.max(1, (int) Math.round(gap / 3.5f));
                    rawCombined.append(" ".repeat(numSpaces));
                }
            }
            rawCombined.append(f.text());
            prevFrag = f;
        }
        String raw = rawCombined.toString();
        int leadingWs = 0;
        while (leadingWs < raw.length() && Character.isWhitespace(raw.charAt(leadingWs))) leadingWs++;
        String trimmedRaw = raw.substring(leadingWs);
        if (!trimmedRaw.startsWith(marker)) return null;
        // Remaining text after marker
        String remainingText = trimmedRaw.substring(marker.length()).stripLeading();
        // Put remaining text in the first non-empty fragment, clear the rest
        boolean firstSet = false;
        for (int fi = 0; fi < frags.size(); fi++) {
            StyledFragment frag = frags.get(fi);
            if (frag.text() == null || frag.text().isEmpty()) continue;
            if (!firstSet) {
                frags.set(fi, new StyledFragment(remainingText, frag.fontName(), frag.fontSize(),
                        frag.bold(), frag.italic(), frag.color(), frag.x(), frag.width()));
                firstSet = true;
            } else {
                frags.set(fi, new StyledFragment("", frag.fontName(), frag.fontSize(),
                        frag.bold(), frag.italic(), frag.color(), frag.x(), frag.width()));
            }
        }
        return new StyledLine(frags, line.startX(), line.endX(), line.y());
    }

    private Paragraph markAsListReplacingLine(Paragraph para, int lineIndex, StyledLine modifiedLine) {
        List<StyledLine> lines = new ArrayList<>(para.lines());
        lines.set(lineIndex, modifiedLine);
        return new Paragraph(lines, para.alignment(), para.leftIndent(),
                true, false, "", 0);
    }

    private StyledLine stripMarkerAtIndex(StyledLine line, int index, String marker) {
        List<StyledFragment> frags = new ArrayList<>(line.fragments());
        if (index < frags.size()) {
            StyledFragment frag = frags.get(index);
            String text = frag.text();
            if (text != null) {
                String trimmed = text.stripLeading();
                if (trimmed.startsWith(marker)) {
                    String newText = trimmed.substring(marker.length()).stripLeading();
                    frags.set(index, new StyledFragment(
                            newText, frag.fontName(), frag.fontSize(),
                            frag.bold(), frag.italic(), frag.color(),
                            frag.x(), frag.width()));
                }
            }
        }
        return new StyledLine(frags, line.startX(), line.endX(), line.y());
    }

    private StyledLine removeFragmentAtIndex(StyledLine line, int index) {
        List<StyledFragment> frags = new ArrayList<>(line.fragments());
        if (index < frags.size()) frags.remove(index);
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
