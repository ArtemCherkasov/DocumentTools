package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.Skeleton;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TableSkeletonTest {

    private StyledFragment frag(String text, float x, float width) {
        return new StyledFragment(text, "Arial", 10, false, false, "000000", x, width);
    }

    private StyledLine line(float y, StyledFragment... frags) {
        float startX = frags[0].x();
        float endX = frags[frags.length - 1].x() + frags[frags.length - 1].width();
        return new StyledLine(List.of(frags), startX, endX, y);
    }

    @Test
    void bilateralEdges_produceCorrectGridX() {
        // Gaps >= 15pt (ROW_GAP_THRESHOLD) to be treated as column separators
        StyledLine row1 = line(10,
                frag("A", 50, 30),
                frag("B", 100, 50));
        StyledLine row2 = line(20,
                frag("C", 50, 30),
                frag("D", 100, 50));

        TableSkeleton skeleton = new TableSkeleton();
        Skeleton result = skeleton.build(List.of(row1, row2));

        assertTrue(result.valid());
        assertTrue(result.gridX().size() >= 3, "Should have left, boundary, right");
        float boundary = result.gridX().get(1);
        assertTrue(boundary > 85 && boundary < 110, "Boundary near 100, got " + boundary);
    }

    @Test
    void fullWidthRow_notSplitBySpuriousBoundaries() {
        // Gaps >= 15pt for column rows, full-width row has a single fragment
        StyledLine row1 = line(10,
                frag("A", 50, 35),
                frag("B", 100, 50));
        StyledLine row2 = line(20,
                frag("C", 50, 35),
                frag("D", 100, 50));
        StyledLine fullRow = line(30,
                frag("Full width text here", 50, 100));

        TableSkeleton skeleton = new TableSkeleton();
        Skeleton result = skeleton.build(List.of(row1, row2, fullRow));

        assertTrue(result.fullWidthRows().contains(2),
                "Full-width row should not be split");
    }
}
