package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.ColumnRegion;
import com.documenttools.service.pdf.model.ContentBlock;
import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TableInferrerDemoteTest {

    private StyledFragment frag(String text, float x, float width) {
        return new StyledFragment(text, "Arial", 10, false, false, "000000", x, width);
    }

    private StyledLine line(float y, StyledFragment... frags) {
        float startX = frags[0].x();
        float endX = frags[frags.length - 1].x() + frags[frags.length - 1].width();
        return new StyledLine(List.of(frags), startX, endX, y);
    }

    @Test
    void fullWidthDominantRegion_isDemotedToText() {
        // 5 full-width rows + 5 core (2-fragment) rows + 5 full-width rows
        // 10/15 = 67% have no column-level gap → demoted by shouldDemoteToText (>60%)
        List<StyledLine> lines = new ArrayList<>();
        // Full-width rows above (1 fragment, no column gap)
        for (int i = 0; i < 5; i++) {
            lines.add(line(10 + i * 12, frag("Full width text line " + i, 50, 130)));
        }
        // Core rows (2 fragments, gap = 130 - 110 = 20pt >= MIN_COLUMN_GAP=15)
        for (int i = 0; i < 5; i++) {
            lines.add(line(70 + i * 12,
                    frag("Left" + i, 50, 60),
                    frag("Right" + i, 130, 60)));
        }
        // Full-width rows below
        for (int i = 0; i < 5; i++) {
            lines.add(line(130 + i * 12, frag("Full width text line below " + i, 50, 130)));
        }

        TableInferrer inferrer = new TableInferrer(true);
        List<ContentBlock> blocks = inferrer.inferTablesAndText(lines,
                new ColumnRegion(50, 190, 10, 178));

        boolean hasTable = blocks.stream().anyMatch(b -> b instanceof ContentBlock.TableBlock);
        assertFalse(hasTable, "Full-width dominant region should be demoted to text");
    }

    @Test
    void shortTextTwoColumns_detectedAsTable() {
        // 10 rows with 2 fragments each, gap = 20pt (>= MIN_COLUMN_GAP=15)
        List<StyledLine> lines = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            lines.add(line(10 + i * 12,
                    frag("Sig" + i, 50, 40),
                    frag("Val" + i, 110, 30)));  // gap = 110 - 90 = 20pt
        }

        TableInferrer inferrer = new TableInferrer(true);
        List<ContentBlock> blocks = inferrer.inferTablesAndText(lines,
                new ColumnRegion(50, 140, 10, 118));

        boolean hasTable = blocks.stream().anyMatch(b -> b instanceof ContentBlock.TableBlock);
        assertTrue(hasTable, "Short-text 2-column with 20pt gap should be detected as table");
    }
}
