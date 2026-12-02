package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * PageBlock — either a text region (list of styled lines) or a table region.
 * Used by TableDetector to split a page into sequential text/table blocks.
 */
public sealed interface PageBlock permits PageBlock.TextBlock, PageBlock.TableBlock {

    record TextBlock(List<StyledLine> lines) implements PageBlock {}
    record TableBlock(TableData table) implements PageBlock {}
}
