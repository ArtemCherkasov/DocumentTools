package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * StyledLine — a line of text composed of one or more styled fragments,
 * with positional information for alignment detection.
 */
public record StyledLine(
        List<StyledFragment> fragments,
        float startX,
        float endX,
        float y
) {}
