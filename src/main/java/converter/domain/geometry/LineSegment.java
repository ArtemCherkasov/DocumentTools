package converter.domain.geometry;

/**
 * Линейный сегмент страницы: координата фиксированной оси, диапазон вдоль
 * линии и стиль обводки. Для вертикали {@code fixed} — X, диапазон — Y;
 * для горизонтали {@code fixed} — Y, диапазон — X (ось Y направлена вниз).
 */
public record LineSegment(float fixed, float start, float end,
                          float strokeWidth, int rgb) {

    /** Цвет сегмента в виде #RRGGBB. */
    public String colorHex() {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    /** Явно невидимая линия — белая. */
    public boolean invisible() {
        int red = (rgb >> 16) & 0xFF;
        int green = (rgb >> 8) & 0xFF;
        int blue = rgb & 0xFF;
        return red > 240 && green > 240 && blue > 240;
    }
}
