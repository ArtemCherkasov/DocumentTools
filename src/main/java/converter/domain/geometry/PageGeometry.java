package converter.domain.geometry;

/** Размер страницы исходного PDF в пунктах (1/72 дюйма) и её ориентация. */
public record PageGeometry(float widthPoints, float heightPoints) {

    /** Размер A4 в пунктах — запасной вариант для страниц без геометрии. */
    public static final PageGeometry A4 = new PageGeometry(595f, 842f);

    public boolean landscape() {
        return widthPoints > heightPoints;
    }
}
