package com.documenttools.service.pdf.model;

import java.util.List;

/**
 * ContentBlock — a content element in reading order: paragraph, table, or image.
 */
public sealed interface ContentBlock permits
        ContentBlock.ParagraphBlock,
        ContentBlock.TableBlock,
        ContentBlock.ImageBlock {

    record ParagraphBlock(Paragraph paragraph) implements ContentBlock {}
    record TableBlock(TableData table) implements ContentBlock {}
    record ImageBlock(ExtractedImage image) implements ContentBlock {}
}
