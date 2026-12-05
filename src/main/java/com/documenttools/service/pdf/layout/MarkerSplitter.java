package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TextAlignment;

import java.util.ArrayList;
import java.util.List;

/**
 * Unified mid-marker splitting logic.
 * Replaces duplicated implementations in ListDetector, TableInferrer, and PageLayoutAnalyzer.
 */
public final class MarkerSplitter {

    private static final String[] BULLET_MARKERS = {
            "\u2022",  // bullet
            "\u25A0",  // black square
            "\u2023",  // triangular bullet
            "\u00B7",  // middle dot
            "\u25CB",  // white circle
    };

    private static final String[] CELL_MARKERS = {
            "\u2022",  // bullet
            "\u25A0",  // black square
            "\u2023",  // triangular bullet
            "\u00B7",  // middle dot
            "\u25CB",  // white circle
            "<",       // Webdings arrow
            "\u00AB",  // guillemet
    };

    private MarkerSplitter() {
    }

    public record MidMarkerResult(int index, String marker) {
    }

    // --- Cell-level marker finding (first-in-array order, as in original ListDetector) ---

    public static int[] findMidCellMarker(String text) {
        if (text == null || text.isEmpty()) return null;
        String stripped = text.stripLeading();
        for (String marker : CELL_MARKERS) {
            int idx = stripped.indexOf(marker);
            if (idx > 0) {
                return new int[]{idx, marker.length()};
            }
        }
        return null;
    }

    // --- Line-level splitting (earliest-position, as in original TableInferrer) ---

    public static List<StyledLine> splitLinesAtMidMarkers(List<StyledLine> lines) {
        List<StyledLine> result = new ArrayList<>();
        for (StyledLine line : lines) {
            String combined = combinedLineText(line);
            MidMarkerResult marker = findEarliestMarker(combined);
            if (marker == null) {
                result.add(line);
                continue;
            }
            splitLineIntoLines(line, combined, marker, result);
        }
        return result;
    }

    // --- Paragraph-level splitting (preserves paragraph alignment) ---

    public static List<ContentBlock> splitParagraphAtMidMarker(Paragraph para) {
        String combined = combinedParagraphText(para);
        MidMarkerResult marker = findEarliestMarker(combined);
        if (marker == null) {
            return List.of(new ContentBlock.ParagraphBlock(para));
        }
        return splitParagraphIntoBlocks(para, combined, marker);
    }

    // --- Block-list splitting (delegates to paragraph splitting) ---

    public static List<ContentBlock> splitBlocksAtMidMarkers(List<ContentBlock> blocks) {
        List<ContentBlock> result = new ArrayList<>();
        for (ContentBlock block : blocks) {
            if (block instanceof ContentBlock.ParagraphBlock pb) {
                result.addAll(splitParagraphAtMidMarker(pb.paragraph()));
            } else {
                result.add(block);
            }
        }
        return result;
    }

    // --- Private helpers ---

    private static MidMarkerResult findEarliestMarker(String text) {
        int markerIdx = -1;
        String markerStr = null;
        for (String m : BULLET_MARKERS) {
            int idx = text.indexOf(m, 1);
            if (idx > 0 && (markerIdx < 0 || idx < markerIdx)) {
                markerIdx = idx;
                markerStr = m;
            }
        }
        if (markerIdx < 0) return null;
        return new MidMarkerResult(markerIdx, markerStr);
    }

    private static String combinedLineText(StyledLine line) {
        StringBuilder sb = new StringBuilder();
        for (StyledFragment f : line.fragments()) {
            if (f.text() != null) sb.append(f.text());
        }
        return sb.toString().stripLeading();
    }

    private static String combinedParagraphText(Paragraph para) {
        StringBuilder sb = new StringBuilder();
        for (StyledLine sl : para.lines()) {
            for (StyledFragment f : sl.fragments()) {
                if (f.text() != null) sb.append(f.text());
            }
        }
        return sb.toString().stripLeading();
    }

    private static void splitLineIntoLines(StyledLine line, String combined,
                                           MidMarkerResult marker, List<StyledLine> out) {
        String beforeText = combined.substring(0, marker.index()).stripTrailing();
        String afterText = combined.substring(marker.index() + marker.marker().length()).stripLeading();
        StyledFragment firstFrag = line.fragments().get(0);

        if (!beforeText.isEmpty()) {
            out.add(makeLine(beforeText, firstFrag, line));
        }
        if (!afterText.isEmpty()) {
            String withMarker = marker.marker() + " " + afterText;
            out.add(makeLine(withMarker, firstFrag, line));
        }
    }

    private static List<ContentBlock> splitParagraphIntoBlocks(Paragraph para, String combined,
                                                               MidMarkerResult marker) {
        String beforeText = combined.substring(0, marker.index()).stripTrailing();
        String afterText = combined.substring(marker.index() + marker.marker().length()).stripLeading();
        StyledLine firstLine = para.lines().get(0);
        StyledFragment firstFrag = firstLine.fragments().get(0);
        TextAlignment align = para.alignment();

        List<ContentBlock> blocks = new ArrayList<>();
        if (!beforeText.isEmpty()) {
            StyledLine beforeLine = makeLine(beforeText, firstFrag, firstLine);
            blocks.add(new ContentBlock.ParagraphBlock(
                    new Paragraph(List.of(beforeLine), align, 0, false, false)));
        }
        if (!afterText.isEmpty()) {
            String withMarker = marker.marker() + " " + afterText;
            StyledLine afterLine = makeLine(withMarker, firstFrag, firstLine);
            blocks.add(new ContentBlock.ParagraphBlock(
                    new Paragraph(List.of(afterLine), align, 0, false, false)));
        }
        return blocks;
    }

    private static StyledLine makeLine(String text, StyledFragment template, StyledLine line) {
        StyledFragment frag = new StyledFragment(
                text, template.fontName(), template.fontSize(),
                template.bold(), template.italic(), template.color(),
                template.x(), template.width());
        return new StyledLine(List.of(frag), line.startX(), line.endX(), line.y());
    }
}
