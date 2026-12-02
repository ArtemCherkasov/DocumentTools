package com.documenttools.quality;

import java.util.List;

/**
 * QualityReport — metrics comparing a generated DOCX against an etalon DOCX
 * and the source PDF. Used to track convergence during the rebuild.
 */
public record QualityReport(
        int wordCoveragePercent,
        int paragraphCount,
        int etalonParagraphCount,
        int tableCount,
        int etalonTableCount,
        int tableRowCount,
        int etalonTableRowCount,
        int tableCellCount,
        int etalonTableCellCount,
        int sectionCount,
        int etalonSectionCount,
        int headerFooterPartCount,
        int etalonHeaderFooterPartCount,
        int hyperlinkCount,
        int etalonHyperlinkCount,
        int drawingCount,
        int etalonDrawingCount,
        int literalBulletCount,
        int literalLtCount,
        List<String> rawFontNames,
        double orderSimilarity
) {
    @Override
    public String toString() {
        return """
                === Quality Report ===
                Word coverage:       %d%%
                Paragraphs:           %d  (etalon: %d)
                Tables:               %d  (etalon: %d)
                Table rows:           %d  (etalon: %d)
                Table cells:          %d  (etalon: %d)
                Sections:             %d  (etalon: %d)
                Header/footer parts:  %d  (etalon: %d)
                Hyperlinks:           %d  (etalon: %d)
                Drawings:             %d  (etalon: %d)
                Literal bullets (•):  %d
                Literal '<' glyphs:   %d
                Raw font names:       %s
                Order similarity:     %.4f
                ======================""".formatted(
                wordCoveragePercent,
                paragraphCount, etalonParagraphCount,
                tableCount, etalonTableCount,
                tableRowCount, etalonTableRowCount,
                tableCellCount, etalonTableCellCount,
                sectionCount, etalonSectionCount,
                headerFooterPartCount, etalonHeaderFooterPartCount,
                hyperlinkCount, etalonHyperlinkCount,
                drawingCount, etalonDrawingCount,
                literalBulletCount,
                literalLtCount,
                rawFontNames.isEmpty() ? "(none)" : rawFontNames,
                orderSimilarity);
    }
}
