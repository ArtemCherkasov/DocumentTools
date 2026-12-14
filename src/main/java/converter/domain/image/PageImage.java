package converter.domain.image;

import converter.domain.geometry.Box;

/**
 * Изображение страницы PDF: PNG-данные и положение на странице в координатах
 * с осью Y вниз (как у линий и текста). Размеры — в пунктах.
 */
public record PageImage(int pageIndex, byte[] png,
                        float left, float top, float width, float height) {

    /** Габарит изображения на странице. */
    public Box bounds() {
        return new Box(left, top, left + width, top + height);
    }
}
