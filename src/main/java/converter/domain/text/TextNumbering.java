package converter.domain.text;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Нумерация абзацев: маркер списка («•», «■», «<») или номер пункта («4.1.»,
 * «15.1.1.») в начале строки снимается с текста и запоминается в строке, чтобы
 * DOCX нарисовал номер средствами Word ({@code w:numPr}).
 */
public final class TextNumbering {

    private static final Pattern BULLET = Pattern.compile("^([•■⏹◾▪<‹·–-])\\s+");
    private static final Pattern DECIMAL = Pattern.compile("^(\\d+(?:\\.\\d+)*)\\.\\s+");

    private TextNumbering() {
    }

    /**
     * Строка с нумерацией: маркер/номер убран из текста и первого сегмента.
     * Если маркера нет или от строки ничего не осталось — возвращается исходная.
     * {@code singleLevel} разрешает снимать одноуровневые номера («1. …»);
     * в ячейках такие номера — обычно подписи разделов, их оставляем текстом.
     */
    public static TextLine detect(TextLine line, boolean singleLevel) {
        String text = line.text().stripLeading();
        Numbering numbering = parse(text, singleLevel);
        if (numbering == null) {
            return line;
        }
        int cut = markerEnd(text);
        if (cut <= 0 || cut >= text.length()) {
            return line;
        }
        List<TextSegment> segments = strip(line.segments(), cut);
        if (segments.isEmpty()) {
            return line;
        }
        return new TextLine(text.substring(cut).stripLeading(), line.style(), line.orientation(),
                line.left(), line.top(), line.right(), line.bottom(), segments, numbering);
    }

    /** Строка с нумерацией; одноуровневые номера тоже снимаются. */
    public static TextLine detect(TextLine line) {
        return detect(line, true);
    }

    /** Нумерация по тексту строки или {@code null}, если строка не пункт списка. */
    public static Numbering parse(String text, boolean singleLevel) {
        String value = text.stripLeading();
        Matcher bullet = BULLET.matcher(value);
        if (bullet.find()) {
            return Numbering.bullet(bullet.group(1));
        }
        Matcher decimal = DECIMAL.matcher(value);
        if (!decimal.find()) {
            return null;
        }
        String[] groups = decimal.group(1).split("\\.");
        if (groups.length < 2 && !singleLevel) {
            return null;
        }
        List<Integer> values = new ArrayList<>(groups.length);
        for (String group : groups) {
            values.add(Integer.parseInt(group));
        }
        return Numbering.decimal(values);
    }

    /** Конец маркера/номера в тексте строки или -1, если его нет. */
    private static int markerEnd(String text) {
        Matcher bullet = BULLET.matcher(text);
        if (bullet.find()) {
            return bullet.end();
        }
        Matcher decimal = DECIMAL.matcher(text);
        return decimal.find() ? decimal.end() : -1;
    }

    /**
     * Убирает маркер из начала сегментов. Маркер может быть отдельным
     * сегментом или слит с первой порцией текста.
     */
    private static List<TextSegment> strip(List<TextSegment> segments, int cut) {
        List<TextSegment> result = new ArrayList<>(segments.size());
        int remaining = cut;
        for (TextSegment segment : segments) {
            String text = segment.text();
            if (remaining <= 0) {
                result.add(segment);
                continue;
            }
            if (text.length() <= remaining) {
                // Маркер плюс межсегментный пробел: сегмент исчезает целиком.
                remaining -= text.length() + 1;
                continue;
            }
            String rest = text.substring(remaining).stripLeading();
            remaining = 0;
            if (rest.isEmpty()) {
                continue;
            }
            result.add(segment.withoutPrefix(text.length() - rest.length(), rest));
        }
        return result;
    }
}
