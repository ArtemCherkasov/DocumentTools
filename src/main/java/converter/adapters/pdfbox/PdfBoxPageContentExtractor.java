package converter.adapters.pdfbox;

import converter.domain.geometry.PageGeometry;
import converter.domain.geometry.PageLines;
import converter.domain.image.PageImage;
import converter.domain.text.TextFragment;
import converter.port.input.PageContentExtractor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

import java.io.IOException;
import java.util.List;

/** Содержимое страницы PDF через PDFBox. Действует, пока открыт документ. */
public final class PdfBoxPageContentExtractor implements PageContentExtractor {

    private final PDPage page;
    private final int pageIndex;
    private final PdfBoxLineSegmentExtractor lineExtractor;
    private final PdfBoxTextFragmentExtractor textExtractor;
    private final PdfBoxImageExtractor imageExtractor = new PdfBoxImageExtractor();

    public PdfBoxPageContentExtractor(PDDocument document, PDPage page, int pageIndex) {
        this(page, pageIndex, new PdfBoxLineSegmentExtractor(),
                new PdfBoxTextFragmentExtractor(document));
    }

    public PdfBoxPageContentExtractor(PDPage page, int pageIndex,
                                      PdfBoxLineSegmentExtractor lineExtractor,
                                      PdfBoxTextFragmentExtractor textExtractor) {
        this.page = page;
        this.pageIndex = pageIndex;
        this.lineExtractor = lineExtractor;
        this.textExtractor = textExtractor;
    }

    @Override
    public PageGeometry geometry() {
        PDRectangle box = page.getMediaBox();
        float width = box.getWidth();
        float height = box.getHeight();
        int rotation = page.getRotation();
        if (rotation == 90 || rotation == 270) {
            float swap = width;
            width = height;
            height = swap;
        }
        return new PageGeometry(width, height);
    }

    @Override
    public PageLines lines() throws IOException {
        return lineExtractor.extractSegments(page);
    }

    @Override
    public List<TextFragment> text() throws IOException {
        return textExtractor.extract(pageIndex);
    }

    @Override
    public List<PageImage> images() throws IOException {
        return imageExtractor.extract(page, pageIndex);
    }
}
