package com.documenttools.service.pdf;

import com.documenttools.service.pdf.model.PageSegments;
import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.state.Concatenate;
import org.apache.pdfbox.contentstream.operator.state.Restore;
import org.apache.pdfbox.contentstream.operator.state.Save;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.util.Matrix;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * LineSegmentExtractor — extracts vertical and horizontal line segments from
 * a PDF page's content stream by parsing vector path operators (m, l, re, h).
 * Tracks the CTM via the cm operator for correct coordinate transformation.
 * Produces PageSegments with classified, merged, and deduplicated segments.
 */
public class LineSegmentExtractor {

    private static final float AXIS_TOLERANCE = 2.0f;
    private static final float MERGE_TOLERANCE = 1.0f;

    public PageSegments extractSegments(PDDocument pdf, int pageIndex) {
        try {
            PDPage page = pdf.getPage(pageIndex);
            float pageHeight = page.getMediaBox().getHeight();

            SegmentEngine engine = new SegmentEngine(pageIndex, pageHeight);
            engine.processPage(page);
            return engine.buildResult();
        } catch (Exception e) {
            return PageSegments.empty(pageIndex);
        }
    }

    private static class SegmentEngine extends PDFStreamEngine {
        private final int pageIndex;
        private final float pageHeight;

        private float subpathStartX = 0;
        private float subpathStartY = 0;
        private float currentX = 0;
        private float currentY = 0;
        private boolean hasCurrentPoint = false;

        private final List<float[]> rawVerticals = new ArrayList<>();
        private final List<float[]> rawHorizontals = new ArrayList<>();

        SegmentEngine(int pageIndex, float pageHeight) {
            this.pageIndex = pageIndex;
            this.pageHeight = pageHeight;
            addOperator(new Concatenate(this));
            addOperator(new Save(this));
            addOperator(new Restore(this));
        }

        @Override
        protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
            String name = operator.getName();
            switch (name) {
                case "m" -> handleMoveTo(operands);
                case "l" -> handleLineTo(operands);
                case "re" -> handleRectangle(operands);
                case "h" -> handleClosePath();
                case "n", "S", "s", "f", "F", "f*", "B", "B*", "b", "b*" -> {
                    // End-of-path operators: reset current point
                    hasCurrentPoint = false;
                }
                default -> super.processOperator(operator, operands);
            }
        }

        private void handleMoveTo(List<COSBase> operands) {
            if (operands.size() < 2) return;
            float x = ((COSNumber) operands.get(0)).floatValue();
            float y = ((COSNumber) operands.get(1)).floatValue();
            float[] dev = transform(x, y);
            subpathStartX = dev[0];
            subpathStartY = dev[1];
            currentX = dev[0];
            currentY = dev[1];
            hasCurrentPoint = true;
        }

        private void handleLineTo(List<COSBase> operands) {
            if (!hasCurrentPoint || operands.size() < 2) return;
            float x = ((COSNumber) operands.get(0)).floatValue();
            float y = ((COSNumber) operands.get(1)).floatValue();
            float[] dev = transform(x, y);
            addSegment(currentX, currentY, dev[0], dev[1]);
            currentX = dev[0];
            currentY = dev[1];
        }

        private void handleRectangle(List<COSBase> operands) {
            if (operands.size() < 4) return;
            float x = ((COSNumber) operands.get(0)).floatValue();
            float y = ((COSNumber) operands.get(1)).floatValue();
            float w = ((COSNumber) operands.get(2)).floatValue();
            float h = ((COSNumber) operands.get(3)).floatValue();

            float[] p0 = transform(x, y);
            float[] p1 = transform(x + w, y);
            float[] p2 = transform(x + w, y + h);
            float[] p3 = transform(x, y + h);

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
            if (!hasCurrentPoint) return;
            addSegment(currentX, currentY, subpathStartX, subpathStartY);
            currentX = subpathStartX;
            currentY = subpathStartY;
        }

        private void addSegment(float x0, float y0, float x1, float y1) {
            float dx = Math.abs(x1 - x0);
            float dy = Math.abs(y1 - y0);

            if (dx <= AXIS_TOLERANCE && dy > AXIS_TOLERANCE) {
                float x = (x0 + x1) / 2.0f;
                float ya = Math.min(y0, y1);
                float yb = Math.max(y0, y1);
                rawVerticals.add(new float[]{x, ya, yb});
            } else if (dy <= AXIS_TOLERANCE && dx > AXIS_TOLERANCE) {
                float y = (y0 + y1) / 2.0f;
                float xa = Math.min(x0, x1);
                float xb = Math.max(x0, x1);
                rawHorizontals.add(new float[]{y, xa, xb});
            }
        }

        private float[] transform(float x, float y) {
            Matrix ctm = getGraphicsState().getCurrentTransformationMatrix();
            Point2D pt = new Point2D.Float(x, y);
            ctm.transform(pt);
            float devX = (float) pt.getX();
            float devY = pageHeight - (float) pt.getY();
            return new float[]{devX, devY};
        }

        PageSegments buildResult() {
            List<PageSegments.VerticalSegment> verticals = mergeVerticals(rawVerticals);
            List<PageSegments.HorizontalSegment> horizontals = mergeHorizontals(rawHorizontals);
            return new PageSegments(pageIndex, verticals, horizontals);
        }

        private List<PageSegments.VerticalSegment> mergeVerticals(List<float[]> raw) {
            raw.sort((a, b) -> Float.compare(a[0], b[0]));
            List<float[]> merged = new ArrayList<>();
            for (float[] seg : raw) {
                boolean absorbed = false;
                for (float[] existing : merged) {
                    if (Math.abs(existing[0] - seg[0]) <= MERGE_TOLERANCE) {
                        existing[0] = (existing[0] + seg[0]) / 2.0f;
                        existing[1] = Math.min(existing[1], seg[1]);
                        existing[2] = Math.max(existing[2], seg[2]);
                        existing[3]++;
                        absorbed = true;
                        break;
                    }
                }
                if (!absorbed) {
                    merged.add(new float[]{seg[0], seg[1], seg[2], 1});
                }
            }
            List<PageSegments.VerticalSegment> result = new ArrayList<>();
            for (float[] m : merged) {
                result.add(new PageSegments.VerticalSegment(m[0], m[1], m[2], (int) m[3]));
            }
            return result;
        }

        private List<PageSegments.HorizontalSegment> mergeHorizontals(List<float[]> raw) {
            raw.sort((a, b) -> Float.compare(a[0], b[0]));
            List<float[]> merged = new ArrayList<>();
            for (float[] seg : raw) {
                boolean absorbed = false;
                for (float[] existing : merged) {
                    if (Math.abs(existing[0] - seg[0]) <= MERGE_TOLERANCE) {
                        existing[0] = (existing[0] + seg[0]) / 2.0f;
                        existing[1] = Math.min(existing[1], seg[1]);
                        existing[2] = Math.max(existing[2], seg[2]);
                        existing[3]++;
                        absorbed = true;
                        break;
                    }
                }
                if (!absorbed) {
                    merged.add(new float[]{seg[0], seg[1], seg[2], 1});
                }
            }
            List<PageSegments.HorizontalSegment> result = new ArrayList<>();
            for (float[] m : merged) {
                result.add(new PageSegments.HorizontalSegment(m[0], m[1], m[2], (int) m[3]));
            }
            return result;
        }
    }
}
