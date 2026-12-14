package converter.domain.table;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Индекс разделителей из реальных рёбер: горизонтальные отрезки группируются
 * по Y, вертикальные — по X. Позволяет проверить, нарисована ли линия между
 * двумя соседними ячейками.
 */
final class Separators {

    private final Map<Long, List<long[]>> horizontal = new HashMap<>();
    private final Map<Long, List<long[]>> vertical = new HashMap<>();

    private Separators() {
    }

    static Separators of(List<Edge> edges) {
        Separators separators = new Separators();
        for (Edge edge : edges) {
            long ax = Geometry.quantize(edge.getX1());
            long ay = Geometry.quantize(edge.getY1());
            long bx = Geometry.quantize(edge.getX2());
            long by = Geometry.quantize(edge.getY2());
            if (ay == by) {
                separators.horizontal
                        .computeIfAbsent(ay, key -> new ArrayList<>())
                        .add(new long[]{Math.min(ax, bx), Math.max(ax, bx)});
            } else if (ax == bx) {
                separators.vertical
                        .computeIfAbsent(ax, key -> new ArrayList<>())
                        .add(new long[]{Math.min(ay, by), Math.max(ay, by)});
            }
        }
        return separators;
    }

    /** Есть ли горизонтальный отрезок на y, покрывающий [x1..x2]. */
    boolean hasHorizontal(float y, float x1, float x2) {
        return Geometry.isCovered(horizontal.get(Geometry.quantize(y)),
                Geometry.quantize(x1), Geometry.quantize(x2));
    }

    /** Есть ли вертикальный отрезок на x, покрывающий [y1..y2]. */
    boolean hasVertical(float x, float y1, float y2) {
        return Geometry.isCovered(vertical.get(Geometry.quantize(x)),
                Geometry.quantize(y1), Geometry.quantize(y2));
    }
}
