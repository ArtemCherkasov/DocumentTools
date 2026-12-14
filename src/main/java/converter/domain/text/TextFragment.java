package converter.domain.text;

import converter.domain.geometry.Box;

/**
 * Фрагмент текста страницы PDF в координатах страницы с осью Y вниз.
 *
 * {@code orientation} — поворот текста против часовой стрелки в градусах
 * (0 — обычный горизонтальный текст, 90 — читается снизу вверх, 180, 270).
 *
 * {@code link} — адрес ссылки, если фрагмент попал в аннотацию-гиперссылку PDF
 * или в нём распознан URL/e-mail; иначе {@code null}.
 */
public record TextFragment(String text, int orientation, Box bounds, TextStyle style,
                           String link) {

    public TextFragment {
        bounds = bounds == null ? Box.ZERO : bounds;
        style = style == null ? TextStyle.DEFAULT : style;
        link = link == null || link.isBlank() ? null : link.strip();
    }

    public TextFragment(String text, int orientation, Box bounds, TextStyle style) {
        this(text, orientation, bounds, style, null);
    }

    public TextFragment(String text, int orientation,
                        float left, float top, float right, float bottom, TextStyle style) {
        this(text, orientation, new Box(left, top, right, bottom), style, null);
    }

    public TextFragment(String text, int orientation,
                        float left, float top, float right, float bottom) {
        this(text, orientation, new Box(left, top, right, bottom), TextStyle.DEFAULT, null);
    }

    public float left() {
        return bounds.left();
    }

    public float top() {
        return bounds.top();
    }

    public float right() {
        return bounds.right();
    }

    public float bottom() {
        return bounds.bottom();
    }

    /** Копия фрагмента с адресом ссылки. */
    public TextFragment withLink(String value) {
        return new TextFragment(text, orientation, bounds, style, value);
    }

    /**
     * Принадлежит ли фрагмент прямоугольнику. Используется центр габарита:
     * у повёрнутого текста левый верхний угол может чуть заходить в соседнюю
     * ячейку, хотя сам текст относится к вертикальной колонке.
     */
    public boolean belongsTo(float minX, float minY, float maxX, float maxY) {
        float centerX = (bounds.left() + bounds.right()) / 2f;
        float centerY = (bounds.top() + bounds.bottom()) / 2f;
        return centerX >= minX && centerX <= maxX
                && centerY >= minY && centerY <= maxY;
    }

    /** Принадлежит ли фрагмент прямоугольнику. */
    public boolean belongsTo(Box box) {
        return belongsTo(box.left(), box.top(), box.right(), box.bottom());
    }
}
