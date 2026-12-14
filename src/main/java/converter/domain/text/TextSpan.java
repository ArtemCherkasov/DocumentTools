package converter.domain.text;

/**
 * Фрагмент строки с собственным начертанием: части строки могут быть
 * набраны разными шрифтами, кеглями, жирностью или курсивом (например,
 * «Пожар:» курсивом, остальное — обычным).
 */
public record TextSpan(String text, TextStyle style) {

    public TextSpan {
        style = style == null ? TextStyle.DEFAULT : style;
    }
}
