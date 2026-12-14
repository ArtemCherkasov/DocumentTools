package converter.adapters.pdfbox;

import converter.domain.image.PageImage;
import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;

import javax.imageio.ImageIO;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Извлекает изображения страницы вместе с их положением. Координаты
 * переводятся в систему страницы с осью Y вниз, как у линий и текста.
 */
public final class PdfBoxImageExtractor {

    public List<PageImage> extract(PDPage page, int pageIndex) throws IOException {
        ImageEngine engine = new ImageEngine(page.getMediaBox().getHeight(), pageIndex);
        try {
            engine.processPage(page);
        } catch (IOException | RuntimeException exception) {
            // битые изображения/шрифты не должны ронять конвертацию
        }
        return engine.images();
    }

    private static final class ImageEngine extends PDFStreamEngine {

        private final float pageHeight;
        private final int pageIndex;
        private final List<PageImage> images = new ArrayList<>();

        ImageEngine(float pageHeight, int pageIndex) {
            this.pageHeight = pageHeight;
            this.pageIndex = pageIndex;
            addOperator(new Concatenate(this));
            addOperator(new Save(this));
            addOperator(new Restore(this));
        }

        List<PageImage> images() {
            return images;
        }

        @Override
        protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
            if ("Do".equals(operator.getName()) && !operands.isEmpty()
                    && operands.get(0) instanceof COSName name) {
                PDXObject xObject = getResources().getXObject(name);
                if (xObject instanceof PDImageXObject image) {
                    addImage(image);
                } else if (xObject instanceof PDFormXObject form) {
                    // Картинки (водяные знаки и логотипы) часто лежат внутри форм:
                    // без явного showForm вложенное содержимое не обходится.
                    showForm(form);
                }
            }
            super.processOperator(operator, operands);
        }

        /** Считает прямоугольник изображения по текущей матрице преобразования. */
        private void addImage(PDImageXObject image) {
            Matrix matrix = getGraphicsState().getCurrentTransformationMatrix();
            float minX = Float.MAX_VALUE;
            float minY = Float.MAX_VALUE;
            float maxX = -Float.MAX_VALUE;
            float maxY = -Float.MAX_VALUE;
            float[][] corners = {{0, 0}, {1, 0}, {0, 1}, {1, 1}};
            for (float[] corner : corners) {
                Point2D point = new Point2D.Float(corner[0], corner[1]);
                matrix.transform(point);
                float x = (float) point.getX();
                float y = pageHeight - (float) point.getY();
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
            }

            float width = maxX - minX;
            float height = maxY - minY;
            if (width < 1f || height < 1f) {
                return;
            }

            byte[] png = toPng(image);
            if (png == null) {
                return;
            }
            images.add(new PageImage(pageIndex, png, minX, minY, width, height));
        }

        private static byte[] toPng(PDImageXObject image) {
            try {
                BufferedImage buffered = image.getImage();
                if (buffered == null) {
                    return null;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(buffered, "png", out);
                return out.toByteArray();
            } catch (Exception exception) {
                // экзотические цветовые пространства и битые картинки пропускаем
                return null;
            }
        }
    }
}
