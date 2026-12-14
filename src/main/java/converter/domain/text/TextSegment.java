package converter.domain.text;

import java.util.List;

/**
 * Горизонтально обособленный фрагмент строки: часть строки между большими
 * пробелами (например, подпись слева и сумма справа). Хранит собственные
 * координаты и выравнивание внутри своей области.
 *
 * {@code link} — адрес гиперссылки для всего фрагмента; {@code null}, если
 * фрагмент не является ссылкой. {@code spans} — разбиение текста фрагмента
 * по начертанию; пустой список означает «использовать стиль строки».
 */
public record TextSegment(String text, float left, float top, float right, float bottom,
                          TextAlignment alignment, String link, List<TextSpan> spans) {

    public TextSegment {
        alignment = alignment == null ? TextAlignment.LEFT : alignment;
        link = link == null || link.isBlank() ? null : link.strip();
        spans = spans == null ? List.of() : List.copyOf(spans);
    }

    public TextSegment(String text, float left, float top, float right, float bottom,
                       TextAlignment alignment, String link) {
        this(text, left, top, right, bottom, alignment, link, List.of());
    }

    public TextSegment(String text, float left, float top, float right, float bottom,
                       TextAlignment alignment) {
        this(text, left, top, right, bottom, alignment, null, List.of());
    }

    public TextSegment(String text, float left, float top, float right, float bottom) {
        this(text, left, top, right, bottom, TextAlignment.LEFT, null, List.of());
    }

    /** Копия фрагмента с адресом ссылки. */
    public TextSegment withLink(String value) {
        return new TextSegment(text, left, top, right, bottom, alignment, value, spans);
    }

    /** Копия фрагмента без первых {@code count} символов текста. */
    public TextSegment withoutPrefix(int count, String rest) {
        if (spans.isEmpty() || count <= 0) {
            return new TextSegment(rest, left, top, right, bottom, alignment, link, spans);
        }
        List<TextSpan> trimmed = new java.util.ArrayList<>(spans.size());
        int skip = count;
        for (TextSpan span : spans) {
            String value = span.text();
            if (skip >= value.length()) {
                skip -= value.length();
                continue;
            }
            String part = skip > 0 ? value.substring(skip) : value;
            skip = 0;
            if (!part.isEmpty()) {
                trimmed.add(new TextSpan(part, span.style()));
            }
        }
        return new TextSegment(rest, left, top, right, bottom, alignment, link, trimmed);
    }
}
