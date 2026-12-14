package converter.domain.table;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Выравнивание координат: близко стоящие X (в диапазоне ±2) и такие же Y
 * заменяются на среднее группы, округлённое до одного знака после запятой.
 * Применяется ко всем графам сразу, чтобы линии разных таблиц совпадали.
 */
public final class CoordinateAligner {

    private static final float TOLERANCE = 2.0f;

    private CoordinateAligner() {
    }

    public static void align(List<TableGraph> tables) {
        Map<Float, Float> xMap = buildAlignmentMap(tables, true);
        Map<Float, Float> yMap = buildAlignmentMap(tables, false);
        for (TableGraph table : tables) {
            table.remapCoordinates(xMap, yMap);
        }
    }

    private static Map<Float, Float> buildAlignmentMap(List<TableGraph> tables, boolean xAxis) {
        TreeSet<Float> sorted = new TreeSet<>();
        for (TableGraph table : tables) {
            for (Edge edge : table.getEdges()) {
                if (xAxis) {
                    sorted.add(edge.getX1());
                    sorted.add(edge.getX2());
                } else {
                    sorted.add(edge.getY1());
                    sorted.add(edge.getY2());
                }
            }
        }

        Map<Float, Float> map = new HashMap<>();
        List<Float> group = new ArrayList<>();
        for (float value : sorted) {
            if (group.isEmpty() || value - group.get(group.size() - 1) <= TOLERANCE) {
                group.add(value);
            } else {
                flushGroup(group, map);
                group.add(value);
            }
        }
        flushGroup(group, map);
        return map;
    }

    /** Считает среднее группы, округляет до 1 знака и записывает в карту. */
    private static void flushGroup(List<Float> group, Map<Float, Float> map) {
        if (group.isEmpty()) {
            return;
        }
        float sum = 0;
        for (float value : group) {
            sum += value;
        }
        float average = Math.round((sum / group.size()) * 10.0f) / 10.0f;
        for (float value : group) {
            map.put(value, average);
        }
        group.clear();
    }
}
