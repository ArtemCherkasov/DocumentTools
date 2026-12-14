package converter.domain.text;

import java.util.List;

/**
 * Нумерация абзаца Word-списком: маркер списка или номер пункта.
 * {@code values} — значения уровней для автонумерации (15.1.1 → [15, 1, 1]);
 * {@code marker} — символ маркера для списков.
 */
public record Numbering(int level, boolean bullet, String marker, List<Integer> values) {

    public Numbering {
        values = values == null ? List.of() : List.copyOf(values);
    }

    /** Маркер списка: «•», «■», «<» и т.п. */
    public static Numbering bullet(String marker) {
        return new Numbering(0, true, marker, List.of());
    }

    /** Номер пункта: уровень равен числу групп номера. */
    public static Numbering decimal(List<Integer> values) {
        return new Numbering(Math.max(0, values.size() - 1), false, null, values);
    }

    /** Текстовая метка нумерации: маркер списка или «15.1. ». */
    public String label() {
        if (bullet) {
            return (marker == null || marker.isBlank() ? "•" : marker) + " ";
        }
        if (values.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                text.append('.');
            }
            text.append(values.get(i));
        }
        return text.append(". ").toString();
    }
}
