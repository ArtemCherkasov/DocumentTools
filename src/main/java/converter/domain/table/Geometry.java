package converter.domain.table;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Общие геометрические помощники: квантование координат и проверка покрытия отрезка. */
final class Geometry {

    /** Допуск (в десятых долях единицы) при проверке покрытия отрезка линией. */
    static final long COVER_TOLERANCE = 5L;

    private Geometry() {
    }

    /** Квантование координаты (1 знак после запятой) в целое для сравнения. */
    static long quantize(float value) {
        return Math.round(value * 10.0f);
    }

    /** Уникальные координаты (X если xAxis, иначе Y) рёбер, по возрастанию. */
    static List<Float> uniqueCoords(List<Edge> edges, boolean xAxis) {
        Set<Long> seen = new HashSet<>();
        List<Float> result = new ArrayList<>();
        for (Edge edge : edges) {
            addCoord(result, seen, xAxis ? edge.getX1() : edge.getY1());
            addCoord(result, seen, xAxis ? edge.getX2() : edge.getY2());
        }
        result.sort(Float::compare);
        return result;
    }

    private static void addCoord(List<Float> coords, Set<Long> seen, float value) {
        if (seen.add(quantize(value))) {
            coords.add(value);
        }
    }

    /** Покрывает ли хотя бы один интервал отрезок [from..to]. */
    static boolean isCovered(List<long[]> intervals, long from, long to) {
        if (intervals == null) {
            return false;
        }
        for (long[] interval : intervals) {
            if (interval[0] <= from + COVER_TOLERANCE && interval[1] >= to - COVER_TOLERANCE) {
                return true;
            }
        }
        return false;
    }
}
