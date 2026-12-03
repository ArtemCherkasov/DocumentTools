package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.ExtractedImage;
import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.contentstream.operator.state.SetGraphicsStateParameters;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * PdfImageExtractor — extracts embedded images from PDF pages with position and
 * scale information using a PDFStreamEngine to catch the "Do" operator and CTM.
 */
public class PdfImageExtractor {

    public List<ExtractedImage> extractImages(PDDocument pdf, int pageIndex) {
        List<ExtractedImage> images = new ArrayList<>();
        try {
            PDPage page = pdf.getPage(pageIndex);
            float pageHeight = page.getMediaBox().getHeight();
            float pageWidth = page.getMediaBox().getWidth();
            float pageArea = pageWidth * pageHeight;

            ImagePlacementEngine engine = new ImagePlacementEngine(images, pageIndex, pageHeight, pageArea);
            engine.processPage(page);
        } catch (Exception e) {
            // Skip page if processing fails
        }
        return images;
    }

    private static class ImagePlacementEngine extends PDFStreamEngine {
        private final List<ExtractedImage> images;
        private final int pageIndex;
        private final float pageHeight;
        private final float pageArea;

        ImagePlacementEngine(List<ExtractedImage> images, int pageIndex,
                              float pageHeight, float pageArea) {
            this.images = images;
            this.pageIndex = pageIndex;
            this.pageHeight = pageHeight;
            this.pageArea = pageArea;
            // Register operators needed for CTM tracking
            addOperator(new Concatenate(this));                       // cm
            addOperator(new Save(this));                              // q
            addOperator(new Restore(this));                           // Q
            addOperator(new SetGraphicsStateParameters(this));        // gs
        }

        @Override
        protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
            if ("Do".equals(operator.getName())) {
                try {
                    COSName objectName = (COSName) operands.get(0);
                    PDXObject xobj = getResources().getXObject(objectName);
                    if (xobj instanceof PDImageXObject img) {
                        addImage(img);
                    } else if (xobj instanceof PDFormXObject form) {
                        // Recurse into Form XObject (backgrounds are drawn this way)
                        showForm(form);
                    }
                } catch (Exception e) {
                    // Skip unreadable image/form
                }
            }
            super.processOperator(operator, operands);
        }

        private void addImage(PDImageXObject img) throws IOException {
            Matrix ctm = getGraphicsState().getCurrentTransformationMatrix();
            float x = ctm.getTranslateX();
            float y = ctm.getTranslateY();
            float w = ctm.getScalingFactorX();
            float h = ctm.getScalingFactorY();

            float yTopDown = pageHeight - y - h;

            BufferedImage image = img.getImage();
            if (image == null) return;

            // Filter out near-white full-page backgrounds
            float imgArea = Math.abs(w * h);
            if (imgArea >= 0.7f * pageArea && averageBrightness(image) > 250) {
                return;
            }

            ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
            ImageIO.write(image, "png", pngOut);

            images.add(new ExtractedImage(
                    pngOut.toByteArray(),
                    image.getWidth(),
                    image.getHeight(),
                    x, yTopDown,
                    Math.abs(w), Math.abs(h),
                    pageIndex));
        }

        private static double averageBrightness(BufferedImage image) {
            int w = image.getWidth();
            int h = image.getHeight();
            int samples = 0;
            long total = 0;
            int stepX = Math.max(1, w / 20);
            int stepY = Math.max(1, h / 20);
            for (int y = 0; y < h; y += stepY) {
                for (int x = 0; x < w; x += stepX) {
                    int rgb = image.getRGB(x, y);
                    int r = (rgb >> 16) & 0xFF;
                    int g = (rgb >> 8) & 0xFF;
                    int b = rgb & 0xFF;
                    total += (r + g + b) / 3;
                    samples++;
                }
            }
            return samples > 0 ? (double) total / samples : 0;
        }
    }
}
