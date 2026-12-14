package converter.domain.table;

import java.util.List;

/**
 * Сетка таблицы: отсортированные координаты вертикальных и горизонтальных
 * линий. Ячейка (row, col) лежит между xs[col]..xs[col+1] и ys[row]..ys[row+1].
 */
final class GridLines {

    private final List<Float> xs;
    private final List<Float> ys;

    private GridLines(List<Float> xs, List<Float> ys) {
        this.xs = xs;
        this.ys = ys;
    }

    static GridLines of(List<Edge> edges) {
        return new GridLines(Geometry.uniqueCoords(edges, true), Geometry.uniqueCoords(edges, false));
    }

    List<Float> xs() {
        return xs;
    }

    List<Float> ys() {
        return ys;
    }

    int columns() {
        return Math.max(0, xs.size() - 1);
    }

    int rows() {
        return Math.max(0, ys.size() - 1);
    }

    boolean isEmpty() {
        return columns() == 0 || rows() == 0;
    }
}
