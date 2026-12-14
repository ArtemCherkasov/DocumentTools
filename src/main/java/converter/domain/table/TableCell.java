package converter.domain.table;

import converter.domain.geometry.Box;
import converter.domain.geometry.Point;
import converter.domain.text.TextAlignment;
import converter.domain.text.TextStyle;
import converter.domain.text.VerticalAlignment;

import java.util.List;

/**
 * Ячейка таблицы: осевой прямоугольник, позиция в сетке, признаки объединения,
 * текст и стиль рамок.
 *
 * {@code row} — номер ряда сверху вниз, {@code col} — номер столбца слева направо,
 * {@code xMerge}/{@code yMerge} — на сколько ячеек блок растянут вправо/вниз.
 */
public final class TableCell {

    private final Box bounds;

    private int row = -1;
    private int col = -1;
    private int xMerge = 0;
    private int yMerge = 0;
    private CellText text = CellText.EMPTY;
    private CellBorders borders = CellBorders.NONE;

    TableCell(Box bounds) {
        this.bounds = bounds;
    }

    /** Габарит ячейки. */
    public Box bounds() {
        return bounds;
    }

    /** Четыре точки прямоугольника: {{x1,y1},{x2,y2},{x3,y3},{x4,y4}} по часовой стрелке. */
    public float[][] getPoints() {
        Point[] corners = bounds.corners();
        return new float[][]{
            {corners[0].x(), corners[0].y()},
            {corners[1].x(), corners[1].y()},
            {corners[2].x(), corners[2].y()},
            {corners[3].x(), corners[3].y()}
        };
    }

    public float getX1() { return bounds.left(); }
    public float getY1() { return bounds.top(); }
    public float getX2() { return bounds.right(); }
    public float getY2() { return bounds.top(); }
    public float getX3() { return bounds.right(); }
    public float getY3() { return bounds.bottom(); }
    public float getX4() { return bounds.left(); }
    public float getY4() { return bounds.bottom(); }

    public int getRow() { return row; }
    public int getCol() { return col; }
    public int getXMerge() { return xMerge; }
    public int getYMerge() { return yMerge; }

    /** Строка текста с габаритами в исходном PDF или {@code null}. */
    public converter.domain.text.TextLine textLineAt(int index) {
        return text.lineAt(index);
    }

    /** Ширина строки текста в исходном PDF или {@code 0}, если она неизвестна. */
    public float textWidthAt(int index) {
        converter.domain.text.TextLine line = text.lineAt(index);
        if (line == null) {
            return 0f;
        }
        return text.orientation() == 90 || text.orientation() == 270
                ? line.bottom() - line.top()
                : line.right() - line.left();
    }

    /** Строки текста ячейки в порядке чтения; пустой список — текста нет. */
    public List<String> getText() { return text.lines(); }

    /** Поворот текста в ячейке против часовой стрелки в градусах. */
    public int getTextOrientation() { return text.orientation(); }

    /** Начертание текста ячейки. */
    public TextStyle getTextStyle() { return text.style(); }

    /** Горизонтальное выравнивание текста в ячейке. */
    public TextAlignment getTextAlignment() { return text.horizontal(); }

    /** Вертикальное выравнивание текста в ячейке. */
    public VerticalAlignment getVerticalAlignment() { return text.vertical(); }

    /** Стиль и видимость рамок ячейки. */
    public CellBorders getBorders() { return borders; }

    /** Заменить текст ячейки целиком. */
    public void applyText(CellText text) {
        this.text = text == null ? CellText.EMPTY : text;
    }

    void setRow(int row) { this.row = row; }
    void setCol(int col) { this.col = col; }
    void setXMerge(int xMerge) { this.xMerge = xMerge; }
    void setYMerge(int yMerge) { this.yMerge = yMerge; }
    void setBorders(CellBorders borders) { this.borders = borders; }

    /** Скопировать содержимое ячейки с новым правым нижним углом, сохранив признаки объединения. */
    TableCell expandedTo(float right, float bottom) {
        TableCell result = new TableCell(new Box(bounds.left(), bounds.top(), right, bottom));
        result.setRow(row);
        result.setCol(col);
        result.setXMerge(xMerge);
        result.setYMerge(yMerge);
        result.applyText(text);
        result.setBorders(borders);
        return result;
    }

    @Override
    public String toString() {
        return String.format(
                "TableCell[row=%d col=%d xMerge=%d yMerge=%d "
                + "(%.2f,%.2f)-(%.2f,%.2f)]",
                row, col, xMerge, yMerge,
                bounds.left(), bounds.top(), bounds.right(), bounds.bottom());
    }
}
