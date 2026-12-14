package converter.domain.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Строит итоговый список ячеек: объединённые ячейки растягиваются до
 * координат крайней ячейки блока, поглощённые ячейки в результат не попадают.
 */
final class MergeRectangleBuilder {

    private MergeRectangleBuilder() {
    }

    static List<TableCell> build(List<TableCell> cells, Set<Cell> absorbed, GridLines grid) {
        List<TableCell> result = new ArrayList<>();
        if (cells.isEmpty() || grid.isEmpty()) {
            return result;
        }

        for (TableCell cell : cells) {
            if (absorbed.contains(new Cell(cell.getRow(), cell.getCol()))) {
                continue;
            }

            float right = cell.getX3();
            float bottom = cell.getY3();
            if (cell.getXMerge() > 0) {
                int index = Math.min(cell.getCol() + cell.getXMerge() + 1, grid.xs().size() - 1);
                if (index > cell.getCol()) {
                    right = grid.xs().get(index);
                }
            }
            if (cell.getYMerge() > 0) {
                int index = Math.min(cell.getRow() + cell.getYMerge() + 1, grid.ys().size() - 1);
                if (index > cell.getRow()) {
                    bottom = grid.ys().get(index);
                }
            }
            result.add(cell.expandedTo(right, bottom));
        }
        return result;
    }
}
