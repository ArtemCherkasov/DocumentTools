package converter.domain.table;

import converter.domain.geometry.Box;

import java.util.ArrayList;
import java.util.List;

/**
 * Строит ячейки сетки. Воображаемые ячейки в пустых местах (где нет реальных
 * линий) отбрасываются: ячейка существует, если у неё есть горизонтальная
 * сторона или обе вертикальные.
 */
final class CellGridBuilder {

    private CellGridBuilder() {
    }

    static List<TableCell> build(GridLines grid, Separators separators) {
        List<TableCell> cells = new ArrayList<>();
        if (grid.isEmpty()) {
            return cells;
        }

        for (int row = 0; row < grid.rows(); row++) {
            float top = grid.ys().get(row);
            float bottom = grid.ys().get(row + 1);
            for (int col = 0; col < grid.columns(); col++) {
                float left = grid.xs().get(col);
                float right = grid.xs().get(col + 1);
                boolean hasHorizontal = separators.hasHorizontal(top, left, right)
                        || separators.hasHorizontal(bottom, left, right);
                boolean hasVertical = separators.hasVertical(left, top, bottom)
                        && separators.hasVertical(right, top, bottom);
                if (!hasHorizontal && !hasVertical) {
                    continue;
                }
                TableCell cell = new TableCell(new Box(left, top, right, bottom));
                cell.setRow(row);
                cell.setCol(col);
                cells.add(cell);
            }
        }
        return cells;
    }
}
