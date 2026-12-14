package converter.domain.table;

/**
 * Ребро таблицы: координаты концов, евклидова длина, стиль обводки и индексы,
 * которые проставляет {@link TableGraph#assignIndices()}.
 * Индекс -1 означает, что индексы ещё не назначены.
 */
public final class Edge {

    private static final float DEFAULT_STROKE_WIDTH = 1f;
    private static final int DEFAULT_COLOR = 0xFF000000;

    private final float x1;
    private final float y1;
    private final float x2;
    private final float y2;
    private final float length;
    private final float strokeWidth;
    private final int colorRgb;

    private int xIndex = -1;
    private int yIndex = -1;

    public Edge(float x1, float y1, float x2, float y2) {
        this(x1, y1, x2, y2, DEFAULT_STROKE_WIDTH, DEFAULT_COLOR);
    }

    public Edge(float x1, float y1, float x2, float y2, float strokeWidth, int colorRgb) {
        this.x1 = x1;
        this.y1 = y1;
        this.x2 = x2;
        this.y2 = y2;
        this.strokeWidth = strokeWidth;
        this.colorRgb = colorRgb;
        float dx = x2 - x1;
        float dy = y2 - y1;
        this.length = (float) Math.sqrt(dx * dx + dy * dy);
    }

    /** Копия ребра без переноса индексов. */
    Edge(Edge other) {
        this(other.x1, other.y1, other.x2, other.y2, other.strokeWidth, other.colorRgb);
    }

    public float getX1() { return x1; }
    public float getY1() { return y1; }
    public float getX2() { return x2; }
    public float getY2() { return y2; }
    public float getLength() { return length; }

    /** Толщина линии обводки в пунктах. */
    public float getStrokeWidth() { return strokeWidth; }

    /** Цвет линии в виде #RRGGBB. */
    public String getColorHex() { return String.format("#%06X", colorRgb & 0xFFFFFF); }

    /** Цвет линии вместе с альфа-каналом (старший байт). */
    public int getColorRgb() { return colorRgb; }

    /** Явно невидимая линия — белая. */
    public boolean isInvisible() {
        int red = (colorRgb >> 16) & 0xFF;
        int green = (colorRgb >> 8) & 0xFF;
        int blue = colorRgb & 0xFF;
        return red > 240 && green > 240 && blue > 240;
    }

    /** Позиция ребра в порядке слева направо. */
    public int getXIndex() { return xIndex; }

    /** Позиция ребра в порядке сверху вниз. */
    public int getYIndex() { return yIndex; }

    void setXIndex(int xIndex) { this.xIndex = xIndex; }
    void setYIndex(int yIndex) { this.yIndex = yIndex; }

    @Override
    public String toString() {
        return String.format("Edge[(%.2f,%.2f)-(%.2f,%.2f) len=%.2f xIndex=%d yIndex=%d]",
                x1, y1, x2, y2, length, xIndex, yIndex);
    }
}
