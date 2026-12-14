package converter.domain.table;

/**
 * Граница ячейки: видимость, толщина в пунктах и цвет в виде #RRGGBB.
 * Невидимая граница — та, которой в исходном PDF нет (или она белая).
 */
public record BorderSide(boolean visible, float width, String color) {

    public static final BorderSide NONE = new BorderSide(false, 0f, "#000000");

    public static BorderSide of(float width, String color) {
        return new BorderSide(true, width, color);
    }
}
