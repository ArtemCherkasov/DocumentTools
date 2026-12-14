package converter.adapters.svg;

import converter.domain.page.DocumentContent;
import converter.domain.table.Edge;
import converter.domain.table.TableCell;
import converter.domain.table.TableGraph;
import converter.port.export.DocumentExporter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** SVG-визуализация рёбер, ячеек и ячеек с объединениями. */
public final class SvgExporter implements DocumentExporter {

    private static final float PADDING = 20f;
    private static final String EMPTY_SVG =
            "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"100\"/>";

    @Override
    public String id() {
        return "svg";
    }

    @Override
    public List<Path> export(DocumentContent document, Path dir) throws IOException {
        return writeAll(document.tables(), dir);
    }

    /**
     * Пишет по четыре SVG на таблицу: graph_N.svg (рёбра), full_graph_N.svg
     * (полная сетка), rect_N.svg (ячейки), merge_N.svg (ячейки с объединениями).
     */
    public List<Path> writeAll(List<TableGraph> tables, Path dir) throws IOException {
        List<Path> written = new ArrayList<>();
        for (int i = 0; i < tables.size(); i++) {
            TableGraph table = tables.get(i);
            int number = i + 1;
            written.add(write(dir.resolve(String.format("graph_%d.svg", number)), edgesSvg(table.getEdges())));
            written.add(write(dir.resolve(String.format("full_graph_%d.svg", number)), edgesSvg(table.getFullEdges())));
            written.add(write(dir.resolve(String.format("rect_%d.svg", number)), rectanglesSvg(table.getRectangles())));
            written.add(write(dir.resolve(String.format("merge_%d.svg", number)), rectanglesSvg(table.getMergeRectangles())));
        }
        return written;
    }

    public String edgesSvg(List<Edge> edges) {
        if (edges.isEmpty()) {
            return EMPTY_SVG;
        }

        Bounds bounds = new Bounds();
        for (Edge edge : edges) {
            bounds.add(edge.getX1(), edge.getY1());
            bounds.add(edge.getX2(), edge.getY2());
        }
        Bounds.Box box = bounds.box(PADDING);

        StringBuilder svg = new StringBuilder();
        appendHeader(svg, box);

        for (Edge edge : edges) {
            svg.append(String.format(Locale.US,
                    "  <line x1=\"%.2f\" y1=\"%.2f\" x2=\"%.2f\" y2=\"%.2f\" "
                    + "stroke=\"black\" stroke-width=\"0.05\"/>%n",
                    edge.getX1() - box.minX(), edge.getY1() - box.minY(),
                    edge.getX2() - box.minX(), edge.getY2() - box.minY()));
        }

        for (float[] vertex : collectVertices(edges)) {
            float x = vertex[0] - box.minX();
            float y = vertex[1] - box.minY();
            svg.append(String.format(Locale.US,
                    "  <circle cx=\"%.2f\" cy=\"%.2f\" r=\"1\" fill=\"red\"/>%n", x, y));
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%.2f\" font-size=\"2\" fill=\"red\">(%.1f, %.1f)</text>%n",
                    x - 3, y - 3, vertex[0], vertex[1]));
        }

        svg.append("</svg>");
        return svg.toString();
    }

    public String rectanglesSvg(List<TableCell> cells) {
        if (cells.isEmpty()) {
            return EMPTY_SVG;
        }

        Bounds bounds = new Bounds();
        for (TableCell cell : cells) {
            for (float[] point : cell.getPoints()) {
                bounds.add(point[0], point[1]);
            }
        }
        Bounds.Box box = bounds.box(PADDING);

        StringBuilder svg = new StringBuilder();
        appendHeader(svg, box);

        for (TableCell cell : cells) {
            float x = Math.min(cell.getX1(), cell.getX3()) - box.minX();
            float y = Math.min(cell.getY1(), cell.getY3()) - box.minY();
            float width = Math.abs(cell.getX3() - cell.getX1());
            float height = Math.abs(cell.getY3() - cell.getY1());
            svg.append(String.format(Locale.US,
                    "  <rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" "
                    + "fill=\"none\" stroke=\"blue\" stroke-width=\"0.05\"/>%n",
                    x, y, width, height));

            String merge = (cell.getXMerge() > 0 || cell.getYMerge() > 0)
                    ? String.format(Locale.US, " m%d/%d", cell.getXMerge(), cell.getYMerge())
                    : "";
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%.2f\" font-size=\"2\" fill=\"blue\">r%d c%d%s</text>%n",
                    x + width / 2, y + height / 2, cell.getRow(), cell.getCol(), merge));
        }

        svg.append("</svg>");
        return svg.toString();
    }

    private static Path write(Path path, String content) throws IOException {
        Files.writeString(path, content);
        return path;
    }

    private static void appendHeader(StringBuilder svg, Bounds.Box box) {
        svg.append(String.format(Locale.US,
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" height=\"%d\" "
                + "viewBox=\"0 0 %.2f %.2f\">%n",
                (int) box.width(), (int) box.height(), box.width(), box.height()));
        svg.append(String.format(Locale.US,
                "  <rect width=\"%.2f\" height=\"%.2f\" fill=\"white\"/>%n", box.width(), box.height()));
    }

    private static List<float[]> collectVertices(List<Edge> edges) {
        List<float[]> vertices = new ArrayList<>();
        for (Edge edge : edges) {
            addVertex(vertices, edge.getX1(), edge.getY1());
            addVertex(vertices, edge.getX2(), edge.getY2());
        }
        return vertices;
    }

    private static void addVertex(List<float[]> vertices, float x, float y) {
        for (float[] vertex : vertices) {
            if (vertex[0] == x && vertex[1] == y) {
                return;
            }
        }
        vertices.add(new float[]{x, y});
    }

    /** Накопитель габаритов и перевод в координаты SVG. */
    private static final class Bounds {

        private float minX = Float.MAX_VALUE;
        private float minY = Float.MAX_VALUE;
        private float maxX = -Float.MAX_VALUE;
        private float maxY = -Float.MAX_VALUE;

        void add(float x, float y) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }

        Box box(float padding) {
            return new Box(minX - padding, minY - padding,
                    (maxX - minX) + padding * 2, (maxY - minY) + padding * 2);
        }

        /** Габарит в координатах SVG (с отступом, начало в 0,0). */
        record Box(float minX, float minY, float width, float height) {
        }
    }
}
