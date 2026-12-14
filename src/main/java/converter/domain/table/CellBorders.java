package converter.domain.table;

/** Стиль рамок ячейки: по стороне — видимость, толщина и цвет. */
public record CellBorders(BorderSide top, BorderSide right, BorderSide bottom, BorderSide left) {

    public static final CellBorders NONE =
            new CellBorders(BorderSide.NONE, BorderSide.NONE, BorderSide.NONE, BorderSide.NONE);
}
