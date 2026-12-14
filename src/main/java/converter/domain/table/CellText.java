package converter.domain.table;

import converter.domain.text.TextAlignment;
import converter.domain.text.TextLine;
import converter.domain.text.TextStyle;
import converter.domain.text.VerticalAlignment;

import java.util.List;

/**
 * Текст ячейки: строки в порядке чтения вместе с их габаритами в PDF, поворот,
 * начертание и выравнивание. Одно значение на всю ячейку — ячейка меняет текст
 * только целиком.
 */
public record CellText(List<String> lines, List<TextLine> textLines, int orientation,
                       TextStyle style, TextAlignment horizontal, VerticalAlignment vertical) {

    public static final CellText EMPTY = new CellText(List.of(), List.of(), 0, TextStyle.DEFAULT,
            TextAlignment.LEFT, VerticalAlignment.TOP);

    public CellText(List<String> lines, int orientation, TextStyle style,
                    TextAlignment horizontal, VerticalAlignment vertical) {
        this(lines, List.of(), orientation, style, horizontal, vertical);
    }

    public CellText {
        lines = List.copyOf(lines);
        textLines = List.copyOf(textLines);
        style = style == null ? TextStyle.DEFAULT : style;
        horizontal = horizontal == null ? TextAlignment.LEFT : horizontal;
        vertical = vertical == null ? VerticalAlignment.TOP : vertical;
    }

    /** Строка с габаритами или {@code null}, если их нет. */
    public TextLine lineAt(int index) {
        return index < textLines.size() ? textLines.get(index) : null;
    }
}
