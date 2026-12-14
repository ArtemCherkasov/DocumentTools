package converter.domain.table;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Определяет объединённые ячейки. Если между двумя соседними ячейками нет
 * разделителя в реальных рёбрах (вертикального — для соседей справа,
 * горизонтального — для соседей снизу), ячейки объединяются в блок.
 * Левая верхняя ячейка блока получает xMerge = ширина блока - 1 и
 * yMerge = высота блока - 1, у остальных значения нулевые.
 */
final class MergeDetector {

    private MergeDetector() {
    }

    /** Проставляет xMerge/yMerge ячейкам и возвращает множество поглощённых ячеек. */
    static Set<Cell> detect(List<TableCell> cells, GridLines grid, Separators separators) {
        Set<Cell> absorbed = new HashSet<>();
        for (TableCell cell : cells) {
            cell.setXMerge(0);
            cell.setYMerge(0);
        }
        if (cells.isEmpty() || grid.isEmpty()) {
            return absorbed;
        }

        int columns = grid.columns();
        int[] parent = new int[grid.rows() * columns];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }

        Set<Cell> existing = new HashSet<>();
        for (TableCell cell : cells) {
            existing.add(new Cell(cell.getRow(), cell.getCol()));
        }

        for (TableCell cell : cells) {
            int row = cell.getRow();
            int col = cell.getCol();
            if (existing.contains(new Cell(row, col + 1))
                    && !separators.hasVertical(grid.xs().get(col + 1),
                            grid.ys().get(row), grid.ys().get(row + 1))) {
                union(parent, row * columns + col, row * columns + col + 1);
            }
            if (existing.contains(new Cell(row + 1, col))
                    && !separators.hasHorizontal(grid.ys().get(row + 1),
                            grid.xs().get(col), grid.xs().get(col + 1))) {
                union(parent, row * columns + col, (row + 1) * columns + col);
            }
        }

        // Границы каждого блока: {minRow, minCol, maxRow, maxCol}
        Map<Integer, int[]> bounds = new HashMap<>();
        for (TableCell cell : cells) {
            int root = find(parent, cell.getRow() * columns + cell.getCol());
            int[] box = bounds.get(root);
            if (box == null) {
                bounds.put(root, new int[]{cell.getRow(), cell.getCol(),
                        cell.getRow(), cell.getCol()});
            } else {
                box[0] = Math.min(box[0], cell.getRow());
                box[1] = Math.min(box[1], cell.getCol());
                box[2] = Math.max(box[2], cell.getRow());
                box[3] = Math.max(box[3], cell.getCol());
            }
        }

        for (TableCell cell : cells) {
            int[] box = bounds.get(find(parent, cell.getRow() * columns + cell.getCol()));
            boolean anchor = box[0] == cell.getRow() && box[1] == cell.getCol();
            cell.setXMerge(anchor ? box[3] - box[1] : 0);
            cell.setYMerge(anchor ? box[2] - box[0] : 0);
            if (!anchor) {
                absorbed.add(new Cell(cell.getRow(), cell.getCol()));
            }
        }
        return absorbed;
    }

    private static int find(int[] parent, int index) {
        while (parent[index] != index) {
            parent[index] = parent[parent[index]];
            index = parent[index];
        }
        return index;
    }

    private static void union(int[] parent, int first, int second) {
        int rootFirst = find(parent, first);
        int rootSecond = find(parent, second);
        if (rootFirst != rootSecond) {
            parent[rootSecond] = rootFirst;
        }
    }
}
