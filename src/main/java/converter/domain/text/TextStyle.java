package converter.domain.text;

/**
 * Начертание текста из PDF: гарнитура, размер, начертание и цвет
 * (в виде RRGGBB, как ожидает DOCX).
 */
public record TextStyle(String fontName, float fontSize, boolean bold, boolean italic,
                        String color) {

    public static final String DEFAULT_COLOR = "000000";
    public static final TextStyle DEFAULT =
            new TextStyle("Arial", 10f, false, false, DEFAULT_COLOR);

    public TextStyle(String fontName, float fontSize, boolean bold, boolean italic) {
        this(fontName, fontSize, bold, italic, DEFAULT_COLOR);
    }

    /** Размер шрифта в целых пунктах — как его понимает DOCX. */
    public int pointSize() {
        return Math.max(1, Math.round(fontSize));
    }
}
