package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.ExtractedImage;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * PdfImageExtractor — Extracts embedded images from PDF pages and converts
 * them to PNG bytes for embedding in the DOCX output.
 */
public class PdfImageExtractor {

    /**
     * Extract all images from a single page (0-based index).
     */
    public List<ExtractedImage> extractImages(PDDocument pdf, int pageIndex) {
        List<ExtractedImage> images = new ArrayList<>();
        try {
            PDPage page = pdf.getPage(pageIndex);
            PDResources resources = page.getResources();
            if (resources == null) return images;

            for (COSName name : resources.getXObjectNames()) {
                try {
                    PDXObject xobj = resources.getXObject(name);
                    if (xobj instanceof PDImageXObject img) {
                        BufferedImage image = img.getImage();
                        if (image == null) continue;

                        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
                        ImageIO.write(image, "png", pngOut);

                        images.add(new ExtractedImage(
                                pngOut.toByteArray(),
                                image.getWidth(),
                                image.getHeight()));
                    }
                } catch (Exception e) {
                    // Skip unreadable image
                }
            }
        } catch (Exception e) {
            // Skip page if resources can't be read
        }
        return images;
    }
}
