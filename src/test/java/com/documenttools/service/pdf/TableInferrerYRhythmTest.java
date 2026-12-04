package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.StyledFragment;
import com.documenttools.service.pdf.model.StyledLine;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TableInferrerYRhythmTest {

    private StyledLine line(float y, String text) {
        StyledFragment f = new StyledFragment(text, "Arial", 10, false, false, "000000", 50, 100);
        return new StyledLine(List.of(f), 50, 150, y);
    }

    @Test
    void consistentSpacing_returnsTrue() {
        List<StyledLine> lines = List.of(
                line(10, "a"), line(22, "b"), line(34, "c"), line(46, "d"), line(58, "e"));
        TableInferrer inferrer = new TableInferrer();
        assertTrue(inferrer.hasConsistentYRhythm(lines));
    }

    @Test
    void irregularSpacing_returnsFalse() {
        List<StyledLine> lines = List.of(
                line(10, "a"), line(12, "b"), line(40, "c"), line(42, "d"), line(80, "e"));
        TableInferrer inferrer = new TableInferrer();
        assertFalse(inferrer.hasConsistentYRhythm(lines));
    }
}
