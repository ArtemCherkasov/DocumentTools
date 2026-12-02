package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.Hyperlink;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * HyperlinkExtractor — extracts /Link annotations with /URI actions from PDF pages.
 */
public class HyperlinkExtractor {

    /**
     * Extract all hyperlinks from all pages.
     * Coordinates are converted to top-down (y = pageHeight - rect.bottom).
     */
    public List<Hyperlink> extractAll(PDDocument pdf) throws IOException {
        List<Hyperlink> result = new ArrayList<>();
        int pageCount = pdf.getNumberOfPages();

        for (int i = 0; i < pageCount; i++) {
            PDPage page = pdf.getPage(i);
            float pageHeight = page.getMediaBox().getHeight();

            for (PDAnnotation annot : page.getAnnotations()) {
                if (!(annot instanceof PDAnnotationLink link)) continue;

                try {
                    var action = link.getAction();
                    if (!(action instanceof PDActionURI uriAction)) continue;

                    String uri = uriAction.getURI();
                    if (uri == null || uri.isEmpty()) continue;

                    PDRectangle rect = link.getRectangle();
                    float x = rect.getLowerLeftX();
                    float y = pageHeight - rect.getUpperRightY(); // top-down
                    float width = rect.getWidth();
                    float height = rect.getHeight();

                    result.add(new Hyperlink(i, x, y, width, height, uri));
                } catch (Exception e) {
                    // Skip problematic annotation
                }
            }
        }
        return result;
    }
}
