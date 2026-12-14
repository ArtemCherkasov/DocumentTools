package converter.adapters.pdfbox;

import converter.domain.geometry.LineSegment;
import converter.domain.geometry.PageLines;
import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.util.Matrix;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Извлекает вертикальные и горизонтальные линейные сегменты из контент-стрима
 * страницы PDF. Координаты переводятся в систему страницы с осью Y вниз и
 * близкие сегменты склеиваются.
 */
public final class PdfBoxLineSegmentExtractor {

    private static final float AXIS_TOLERANCE = 10.0f;
    private static final float MERGE_TOLERANCE = 5.0f;

    public PageLines extractSegments(PDPage page) throws IOException {
        float pageHeight = page.getMediaBox().getHeight();
        SegmentEngine engine = new SegmentEngine(pageHeight);
        engine.processPage(page);
        return engine.buildResult();
    }

    private static final class SegmentEngine extends PDFStreamEngine {

        private final float pageHeight;

        private float subpathStartX;
        private float subpathStartY;
        private float currentX;
        private float currentY;
        private boolean hasCurrentPoint;

        private final List<LineSegment> rawVerticals = new ArrayList<>();
        private final List<LineSegment> rawHorizontals = new ArrayList<>();
        private final List<LineSegment> pendingVerticals = new ArrayList<>();
        private final List<LineSegment> pendingHorizontals = new ArrayList<>();

        SegmentEngine(float pageHeight) {
            this.pageHeight = pageHeight;
            addOperator(new Concatenate(this));
            addOperator(new Save(this));
            addOperator(new Restore(this));
            ColorOperators.register(this);
        }

        @Override
        protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
            switch (operator.getName()) {
                case "m" -> handleMoveTo(operands);
                case "l" -> handleLineTo(operands);
                case "re" -> handleRectangle(operands);
                case "h" -> handleClosePath();
                // Отрезки учитываем только если путь действительно обводится.
                // Пути отсечения (W/W*) и заливки (f/n) линиями не являются.
                case "S", "s", "B", "B*", "b", "b*" -> commitPath();
                case "f", "F", "f*", "n", "W", "W*" -> discardPath();
                default -> super.processOperator(operator, operands);
            }
        }

        private void commitPath() {
            rawVerticals.addAll(pendingVerticals);
            rawHorizontals.addAll(pendingHorizontals);
            discardPath();
        }

        private void discardPath() {
            pendingVerticals.clear();
            pendingHorizontals.clear();
            hasCurrentPoint = false;
        }

        private void handleMoveTo(List<COSBase> operands) {
            if (operands.size() < 2) {
                return;
            }
            float[] point = transform(number(operands, 0), number(operands, 1));
            subpathStartX = point[0];
            subpathStartY = point[1];
            currentX = point[0];
            currentY = point[1];
            hasCurrentPoint = true;
        }

        private void handleLineTo(List<COSBase> operands) {
            if (!hasCurrentPoint || operands.size() < 2) {
                return;
            }
            float[] point = transform(number(operands, 0), number(operands, 1));
            addSegment(currentX, currentY, point[0], point[1]);
            currentX = point[0];
            currentY = point[1];
        }

        private void handleRectangle(List<COSBase> operands) {
            if (operands.size() < 4) {
                return;
            }
            float x = number(operands, 0);
            float y = number(operands, 1);
            float width = number(operands, 2);
            float height = number(operands, 3);

            float[] p0 = transform(x, y);
            float[] p1 = transform(x + width, y);
            float[] p2 = transform(x + width, y + height);
            float[] p3 = transform(x, y + height);

            addSegment(p0[0], p0[1], p1[0], p1[1]);
            addSegment(p1[0], p1[1], p2[0], p2[1]);
            addSegment(p2[0], p2[1], p3[0], p3[1]);
            addSegment(p3[0], p3[1], p0[0], p0[1]);

            subpathStartX = p0[0];
            subpathStartY = p0[1];
            currentX = p0[0];
            currentY = p0[1];
            hasCurrentPoint = true;
        }

        private void handleClosePath() {
            if (!hasCurrentPoint) {
                return;
            }
            addSegment(currentX, currentY, subpathStartX, subpathStartY);
            currentX = subpathStartX;
            currentY = subpathStartY;
        }

        private void addSegment(float x0, float y0, float x1, float y1) {
            float dx = Math.abs(x1 - x0);
            float dy = Math.abs(y1 - y0);
            float strokeWidth = getGraphicsState().getLineWidth();
            int rgb = strokeColor(getGraphicsState().getStrokingColor());
            if (dx <= AXIS_TOLERANCE && dy > AXIS_TOLERANCE) {
                float x = (x0 + x1) / 2.0f;
                pendingVerticals.add(new LineSegment(x, Math.min(y0, y1), Math.max(y0, y1),
                        strokeWidth, rgb));
            } else if (dy <= AXIS_TOLERANCE && dx > AXIS_TOLERANCE) {
                float y = (y0 + y1) / 2.0f;
                pendingHorizontals.add(new LineSegment(y, Math.min(x0, x1), Math.max(x0, x1),
                        strokeWidth, rgb));
            }
        }

        private static int strokeColor(PDColor color) {
            if (color == null) {
                return 0xFF000000;
            }
            try {
                return color.toRGB();
            } catch (IOException exception) {
                return 0xFF000000;
            }
        }

        private static float number(List<COSBase> operands, int index) {
            return ((COSNumber) operands.get(index)).floatValue();
        }

        private float[] transform(float x, float y) {
            Matrix matrix = getGraphicsState().getCurrentTransformationMatrix();
            Point2D point = new Point2D.Float(x, y);
            matrix.transform(point);
            return new float[]{(float) point.getX(), pageHeight - (float) point.getY()};
        }

        PageLines buildResult() {
            return new PageLines(mergeSegments(rawVerticals), mergeSegments(rawHorizontals));
        }

        /** Склеивает сегменты с близкой координатой, если они перекрываются по длине. */
        private static List<LineSegment> mergeSegments(List<LineSegment> raw) {
            raw.sort((a, b) -> Float.compare(a.fixed(), b.fixed()));
            List<LineSegment> merged = new ArrayList<>();
            for (LineSegment segment : raw) {
                LineSegment absorbed = null;
                for (LineSegment existing : merged) {
                    if (Math.abs(existing.fixed() - segment.fixed()) <= MERGE_TOLERANCE) {
                        float maxStart = Math.max(existing.start(), segment.start());
                        float minEnd = Math.min(existing.end(), segment.end());
                        if (maxStart <= minEnd + MERGE_TOLERANCE) {
                            absorbed = existing;
                            break;
                        }
                    }
                }
                if (absorbed != null) {
                    LineSegment result = new LineSegment(
                            (absorbed.fixed() + segment.fixed()) / 2.0f,
                            Math.min(absorbed.start(), segment.start()),
                            Math.max(absorbed.end(), segment.end()),
                            absorbed.strokeWidth(), absorbed.rgb());
                    merged.set(merged.indexOf(absorbed), result);
                } else {
                    merged.add(segment);
                }
            }
            return merged;
        }
    }
}
