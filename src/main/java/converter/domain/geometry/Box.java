package converter.domain.geometry;

/**
 * Осевой прямоугольник в координатах страницы (ось Y направлена вниз):
 * левый верхний и правый нижний углы. Координаты не нормализуются —
 * все ячейки и блоки строятся с {@code left <= right} и {@code top <= bottom}.
 */
public record Box(float left, float top, float right, float bottom) {

    public static final Box ZERO = new Box(0f, 0f, 0f, 0f);

    public float width() {
        return right - left;
    }

    public float height() {
        return bottom - top;
    }

    public boolean contains(float x, float y) {
        return x >= left && x <= right && y >= top && y <= bottom;
    }

    /** Четыре угла по часовой стрелке: левый верхний, правый верхний, правый нижний, левый нижний. */
    public Point[] corners() {
        return new Point[]{
            new Point(left, top),
            new Point(right, top),
            new Point(right, bottom),
            new Point(left, bottom)
        };
    }

    /** Наименьший прямоугольник, содержащий оба. */
    public Box union(Box other) {
        return new Box(
                Math.min(left, other.left),
                Math.min(top, other.top),
                Math.max(right, other.right),
                Math.max(bottom, other.bottom));
    }
}
