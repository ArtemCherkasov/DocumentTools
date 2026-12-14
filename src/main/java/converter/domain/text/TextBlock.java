package converter.domain.text;

import java.util.List;

/**
 * Блок текста вне таблиц: абзац исходного PDF. Хранит строки с координатами,
 * поворот и преобладающее начертание; нумерация пункта хранится в его первой строке.
 */
public final class TextBlock {

    private final int pageIndex;
    private final float left;
    private final float top;
    private final float right;
    private final float bottom;
    private final int textOrientation;
    private final List<TextLine> lines;
    private final TextStyle style;

    public TextBlock(int pageIndex, float left, float top, float right, float bottom,
                     int textOrientation, List<TextLine> lines, TextStyle style) {
        this.pageIndex = pageIndex;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.textOrientation = textOrientation;
        this.lines = List.copyOf(lines);
        this.style = style;
    }

    /** Номер страницы PDF (с нуля). */
    public int getPageIndex() { return pageIndex; }

    public float getLeft() { return left; }
    public float getTop() { return top; }
    public float getRight() { return right; }
    public float getBottom() { return bottom; }

    /** Поворот текста против часовой стрелки в градусах. */
    public int getTextOrientation() { return textOrientation; }

    /** Строки абзаца в порядке чтения. */
    public List<String> getText() {
        return lines.stream().map(TextLine::text).toList();
    }

    /** Строки абзаца с координатами — для точной вёрстки. */
    public List<TextLine> getLines() { return lines; }

    public TextStyle getStyle() { return style; }

    @Override
    public String toString() {
        return String.format("TextBlock[page=%d orientation=%d (%.2f,%.2f)-(%.2f,%.2f) lines=%d]",
                pageIndex, textOrientation, left, top, right, bottom, lines.size());
    }
}
