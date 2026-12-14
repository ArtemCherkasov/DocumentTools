package converter.application.service;

import converter.domain.geometry.Box;
import converter.domain.table.CellText;
import converter.domain.table.TableCell;
import converter.domain.table.TableGraph;
import converter.domain.text.TextAlignment;
import converter.domain.text.TextFragment;
import converter.domain.text.TextLine;
import converter.domain.text.TextLines;
import converter.domain.text.TextNumbering;
import converter.domain.text.TextStyle;
import converter.domain.text.VerticalAlignment;
import converter.port.table.TextBinder;

import java.util.ArrayList;
import java.util.List;

/**
 * Проставляет в ячейки таблицы текст PDF: фрагмент попадает в ячейку, если его
 * левая верхняя точка лежит внутри неё. Фрагменты группируются в строки — каждая
 * строка ячейки в исходном PDF даёт отдельный элемент списка. Порядок строк и
 * символов зависит от поворота текста (0/90/180/270 градусов против часовой
 * стрелки), поворот и преобладающее начертание сохраняются в ячейке,
 * выравнивание вычисляется по положению текста внутри ячейки.
 */
public final class DefaultTextBinder implements TextBinder {

    private static final float ALIGN_TOLERANCE = 0.15f;

    @Override
    public void bind(TableGraph table, List<TextFragment> fragments) {
        for (TableCell cell : table.getMergeRectangles()) {
            bind(cell, fragments);
        }
    }

    private static void bind(TableCell cell, List<TextFragment> fragments) {
        List<TextFragment> inside = containing(cell, fragments);
        if (inside.isEmpty()) {
            return;
        }
        int orientation = dominantOrientation(inside);
        List<TextLine> lines = new ArrayList<>();
        for (TextLine line : TextLines.group(inside, orientation)) {
            lines.add(line);
        }
        if (lines.isEmpty()) {
            return;
        }

        TextStyle style = TextLines.dominantStyle(inside);
        Box cellBounds = cell.bounds();
        float[] text = TextLines.bounds(inside);
        cell.applyText(new CellText(
                lines.stream().map(TextLine::text).toList(),
                lines,
                orientation,
                style,
                horizontalAlignment(cellBounds, lines, style.fontSize(), orientation),
                verticalAlignment(cellBounds, text, style.fontSize())));
    }

    private static List<TextFragment> containing(TableCell cell, List<TextFragment> fragments) {
        List<TextFragment> inside = new ArrayList<>();
        for (TextFragment fragment : fragments) {
            if (fragment.belongsTo(cell.bounds())) {
                inside.add(fragment);
            }
        }
        return inside;
    }

    /** Преобладающий поворот текста в ячейке: обычно все фрагменты повёрнуты одинаково. */
    private static int dominantOrientation(List<TextFragment> fragments) {
        int best = 0;
        int bestCount = -1;
        for (int orientation : new int[]{0, 90, 180, 270}) {
            int count = 0;
            for (TextFragment fragment : fragments) {
                if (fragment.orientation() == orientation) {
                    count++;
                }
            }
            if (count > bestCount) {
                best = orientation;
                bestCount = count;
            }
        }
        return best;
    }

    /**
     * Выравнивание по строкам ячейки, а не по общему габариту: у абзаца во всю
     * ширину левый и правый отступы одинаковы, и по габариту он ошибочно
     * считался бы центрированным. Левое/правое выравнивание видно по тому, что
     * большинство строк начинается (или заканчивается) в одной точке.
     */
    private static TextAlignment horizontalAlignment(Box cell, List<TextLine> lines,
                                                     float fontSize, int orientation) {
        boolean vertical = orientation == 90 || orientation == 270;
        if (lines.size() <= 1) {
            TextLine line = lines.get(0);
            float textLength = vertical ? line.bottom() - line.top()
                    : line.right() - line.left();
            float cellLength = vertical ? cell.height() : cell.width();
            // Строка почти во всю ячейку: центрирование в Word может перенести
            // последний символ. Ставим слева, как в эталоне.
            if (cellLength > 0 && textLength >= cellLength * 0.9f) {
                return TextAlignment.LEFT;
            }
            float leftGap = line.left() - cell.left();
            float rightGap = cell.right() - line.right();
            float tolerance = Math.max(0.75f, fontSize * 0.15f);
            if (Math.abs(leftGap - rightGap) <= tolerance) {
                return TextAlignment.CENTER;
            }
            return leftGap > rightGap ? TextAlignment.RIGHT : TextAlignment.LEFT;
        }
        float minLeft = Float.MAX_VALUE;
        float maxRight = -Float.MAX_VALUE;
        for (TextLine line : lines) {
            minLeft = Math.min(minLeft, line.left());
            maxRight = Math.max(maxRight, line.right());
        }
        float tolerance = Math.max(1f, fontSize * 0.5f);
        int leftLines = 0;
        int rightLines = 0;
        for (TextLine line : lines) {
            if (Math.abs(line.left() - minLeft) <= tolerance) {
                leftLines++;
            }
            if (Math.abs(line.right() - maxRight) <= tolerance) {
                rightLines++;
            }
        }
        int count = lines.size();
        if (leftLines * 2 >= count && leftLines >= rightLines) {
            return TextAlignment.LEFT;
        }
        if (rightLines * 2 >= count) {
            return TextAlignment.RIGHT;
        }
        return TextAlignment.CENTER;
    }

    private static VerticalAlignment verticalAlignment(Box cell, float[] text, float fontSize) {
        float height = cell.height();
        float topGap = text[1] - cell.top();
        float bottomGap = cell.bottom() - text[3];
        float tolerance = Math.max(height * ALIGN_TOLERANCE, fontSize * 0.5f);
        if (Math.abs(topGap - bottomGap) <= tolerance) {
            return VerticalAlignment.CENTER;
        }
        return topGap > bottomGap ? VerticalAlignment.BOTTOM : VerticalAlignment.TOP;
    }
}
