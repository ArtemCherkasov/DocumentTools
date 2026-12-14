package converter.domain.text;

import java.util.List;

/**
 * Строка текста, собранная из посимвольных фрагментов PDF: сам текст, его
 * начертание, поворот и координаты в системе страницы (ось Y вниз).
 * Дополнительно хранит обособленные фрагменты строки (колонки) с их
 * выравниванием и нумерацию пункта, если строка начинает абзац списка.
 */
public record TextLine(String text, TextStyle style, int orientation,
                       float left, float top, float right, float bottom,
                       List<TextSegment> segments, Numbering numbering) {

    public TextLine {
        segments = segments == null ? List.of() : List.copyOf(segments);
    }

    /** Строка без нумерации и без разбиения на колонки: весь текст — один фрагмент. */
    public TextLine(String text, TextStyle style, int orientation,
                    float left, float top, float right, float bottom) {
        this(text, style, orientation, left, top, right, bottom,
                List.of(new TextSegment(text, left, top, right, bottom, TextAlignment.LEFT)),
                null);
    }

    /** Строка с сегментами, но без нумерации. */
    public TextLine(String text, TextStyle style, int orientation,
                    float left, float top, float right, float bottom,
                    List<TextSegment> segments) {
        this(text, style, orientation, left, top, right, bottom, segments, null);
    }

    /** Копия строки с нумерацией пункта. */
    public TextLine withNumbering(Numbering value) {
        return new TextLine(text, style, orientation, left, top, right, bottom, segments, value);
    }

    /** Толщина строки поперёк направления текста. */
    public float thickness() {
        boolean vertical = orientation == 90 || orientation == 270;
        return vertical ? right - left : bottom - top;
    }
}
