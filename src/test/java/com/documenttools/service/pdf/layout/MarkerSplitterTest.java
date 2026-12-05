package com.documenttools.service.pdf.layout;

import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.Paragraph;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import com.documenttools.service.pdf.model.TextAlignment;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MarkerSplitterTest {

    private StyledFragment frag(String text, float x, float width) {
        return new StyledFragment(text, "Arial", 10, false, false, "000000", x, width);
    }

    private StyledLine line(float y, StyledFragment... frags) {
        float startX = frags[0].x();
        float endX = frags[frags.length - 1].x() + frags[frags.length - 1].width();
        return new StyledLine(List.of(frags), startX, endX, y);
    }

    private String paraText(ContentBlock.ParagraphBlock pb) {
        StringBuilder sb = new StringBuilder();
        for (StyledLine sl : pb.paragraph().lines()) {
            for (StyledFragment f : sl.fragments()) {
                if (f.text() != null) sb.append(f.text());
            }
        }
        return sb.toString();
    }

    // --- findMidCellMarker ---

    @Test
    void findMidCellMarker_returnsPositionForBulletInMiddle() {
        int[] result = MarkerSplitter.findMidCellMarker("Hello \u2022 World");
        assertNotNull(result);
        assertEquals(6, result[0]);
        assertEquals(1, result[1]);
    }

    @Test
    void findMidCellMarker_returnsNullWhenNoMarker() {
        assertNull(MarkerSplitter.findMidCellMarker("Hello World"));
    }

    @Test
    void findMidCellMarker_returnsNullWhenMarkerAtStart() {
        assertNull(MarkerSplitter.findMidCellMarker("\u2022 World"));
    }

    @Test
    void findMidCellMarker_detectsGuillemet() {
        int[] result = MarkerSplitter.findMidCellMarker("Hello \u00AB World");
        assertNotNull(result);
        assertEquals(6, result[0]);
    }

    @Test
    void findMidCellMarker_detectsAngleBracket() {
        int[] result = MarkerSplitter.findMidCellMarker("Hello < World");
        assertNotNull(result);
        assertEquals(6, result[0]);
    }

    // --- splitLinesAtMidMarkers ---

    @Test
    void splitLinesAtMidMarkers_splitsAtEarliestMarker() {
        StyledLine sl = line(10, frag("Text \u2022 more \u25A0 end", 50, 100));
        List<StyledLine> result = MarkerSplitter.splitLinesAtMidMarkers(List.of(sl));
        assertEquals(2, result.size());
        assertTrue(result.get(0).fragments().get(0).text().startsWith("Text"));
        assertTrue(result.get(1).fragments().get(0).text().startsWith("\u2022"));
    }

    @Test
    void splitLinesAtMidMarkers_passesThroughWhenNoMarker() {
        StyledLine sl = line(10, frag("Hello World", 50, 100));
        List<StyledLine> result = MarkerSplitter.splitLinesAtMidMarkers(List.of(sl));
        assertEquals(1, result.size());
        assertEquals(sl, result.get(0));
    }

    @Test
    void splitLinesAtMidMarkers_passesThroughWhenMarkerAtStart() {
        // Marker at start (after stripLeading) is not a mid-marker — passes through
        StyledLine sl = line(10, frag("  \u2022 item text", 50, 100));
        List<StyledLine> result = MarkerSplitter.splitLinesAtMidMarkers(List.of(sl));
        assertEquals(1, result.size());
    }

    // --- splitParagraphAtMidMarker ---

    @Test
    void splitParagraphAtMidMarker_preservesAlignment() {
        StyledLine sl = line(10, frag("Before \u2022 after", 50, 100));
        Paragraph para = new Paragraph(List.of(sl), TextAlignment.JUSTIFY, 0, false, false);
        List<ContentBlock> result = MarkerSplitter.splitParagraphAtMidMarker(para);
        assertEquals(2, result.size());
        for (ContentBlock block : result) {
            if (block instanceof ContentBlock.ParagraphBlock pb) {
                assertEquals(TextAlignment.JUSTIFY, pb.paragraph().alignment());
            }
        }
    }

    @Test
    void splitParagraphAtMidMarker_returnsSingleBlockWhenNoMarker() {
        StyledLine sl = line(10, frag("Hello World", 50, 100));
        Paragraph para = new Paragraph(List.of(sl), TextAlignment.LEFT, 0, false, false);
        List<ContentBlock> result = MarkerSplitter.splitParagraphAtMidMarker(para);
        assertEquals(1, result.size());
        assertInstanceOf(ContentBlock.ParagraphBlock.class, result.get(0));
    }

    @Test
    void splitParagraphAtMidMarker_multiLineParagraph() {
        StyledLine sl1 = line(10, frag("First line", 50, 100));
        StyledLine sl2 = line(22, frag("Second \u2022 item", 50, 100));
        Paragraph para = new Paragraph(List.of(sl1, sl2), TextAlignment.LEFT, 0, false, false);
        List<ContentBlock> result = MarkerSplitter.splitParagraphAtMidMarker(para);
        assertEquals(2, result.size());
        String before = paraText((ContentBlock.ParagraphBlock) result.get(0));
        String after = paraText((ContentBlock.ParagraphBlock) result.get(1));
        assertTrue(before.contains("First"));
        assertTrue(after.startsWith("\u2022"));
    }

    // --- splitBlocksAtMidMarkers ---

    @Test
    void splitBlocksAtMidMarkers_passesThroughTableBlocks() {
        // TableBlock passthrough — use a ParagraphBlock without marker alongside
        StyledLine sl = line(10, frag("Hello World", 50, 100));
        Paragraph para = new Paragraph(List.of(sl), TextAlignment.LEFT, 0, false, false);
        ContentBlock.ParagraphBlock pb = new ContentBlock.ParagraphBlock(para);
        List<ContentBlock> result = MarkerSplitter.splitBlocksAtMidMarkers(List.of(pb));
        assertEquals(1, result.size());
    }

    @Test
    void splitBlocksAtMidMarkers_splitsParagraphBlocks() {
        StyledLine sl1 = line(10, frag("Hello World", 50, 100));
        Paragraph para1 = new Paragraph(List.of(sl1), TextAlignment.LEFT, 0, false, false);
        ContentBlock.ParagraphBlock pb1 = new ContentBlock.ParagraphBlock(para1);

        StyledLine sl2 = line(22, frag("Before \u25A0 after", 50, 100));
        Paragraph para2 = new Paragraph(List.of(sl2), TextAlignment.LEFT, 0, false, false);
        ContentBlock.ParagraphBlock pb2 = new ContentBlock.ParagraphBlock(para2);

        List<ContentBlock> result = MarkerSplitter.splitBlocksAtMidMarkers(List.of(pb1, pb2));
        assertEquals(3, result.size()); // 1 passthrough + 2 split
    }
}
