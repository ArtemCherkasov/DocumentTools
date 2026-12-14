package converter.domain.geometry;

import java.util.List;

/**
 * Линейные сегменты страницы в координатах страницы (ось Y направлена вниз):
 * вертикали и горизонтали вместе со стилем обводки.
 */
public record PageLines(List<LineSegment> verticals, List<LineSegment> horizontals) {

    public PageLines {
        verticals = List.copyOf(verticals);
        horizontals = List.copyOf(horizontals);
    }

    public boolean hasTableLines() {
        return !verticals.isEmpty() && !horizontals.isEmpty();
    }
}
