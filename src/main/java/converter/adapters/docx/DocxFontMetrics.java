package converter.adapters.docx;

import converter.domain.text.TextStyle;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Ширины текста в пунктах для подгонки строк под PDF ({@code w:w}).
 *
 * Метрики стандартных гарнитур Word (Arial, Arial Narrow, Times New Roman,
 * Courier New, Calibri, Cambria, Webdings, Wingdings) лежат в ресурсе
 * {@code /converter/font-widths.bin.gz} как продвижения глифов в 1/10000000 em.
 * Благодаря этому расчёт не зависит от шрифтов, установленных в ОС, и даёт
 * одинаковый результат на Windows, Linux и в контейнерах. Для остальных
 * гарнитур используется прежний расчёт через системный шрифт AWT.
 *
 * Размер шрифта округляется вниз до 1/64 пункта — так же, как это делает
 * среда выполнения Java2D, поэтому ширины совпадают с прежним результатом.
 */
final class DocxFontMetrics {

    private static final String RESOURCE = "/converter/font-widths.bin.gz";
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static final Map<String, Family> FAMILIES = load();

    private DocxFontMetrics() {
    }

    /** Ширина текста в пунктах для гарнитуры и размера из PDF. */
    static float textWidth(String text, TextStyle style) {
        Family family = FAMILIES.get(canonical(style.fontName()));
        if (family != null) {
            int styleIndex = (style.bold() ? 1 : 0) | (style.italic() ? 2 : 0);
            StyleTable table = family.styles()[styleIndex];
            double advance = 0;
            for (int i = 0; i < text.length(); ) {
                int codePoint = text.codePointAt(i);
                i += Character.charCount(codePoint);
                advance += table.advance(codePoint);
            }
            double size = Math.floor(style.fontSize() * 64.0) / 64.0;
            return (float) (advance / 100000000.0 * size);
        }
        return systemWidth(text, style);
    }

    /** Резервный расчёт через системный шрифт для нестандартных гарнитур. */
    private static float systemWidth(String text, TextStyle style) {
        try {
            int awtStyle = Font.PLAIN;
            if (style.bold()) {
                awtStyle |= Font.BOLD;
            }
            if (style.italic()) {
                awtStyle |= Font.ITALIC;
            }
            Font font = new Font(style.fontName(), awtStyle, 12)
                    .deriveFont(style.fontSize());
            // Если гарнитуры нет в системе, Word всё равно подставит другую,
            // и наша оценка ширины станет неверной — лучше не масштабировать.
            if (!font.getFamily().equalsIgnoreCase(style.fontName())) {
                return 0f;
            }
            return (float) font.getStringBounds(text, FRC).getWidth();
        } catch (RuntimeException exception) {
            return 0f;
        }
    }

    private static String canonical(String name) {
        if (name == null) {
            return "";
        }
        String lower = name.trim().toLowerCase(Locale.ROOT);
        switch (lower) {
            case "helvetica":
                return "arial";
            case "times":
                return "times new roman";
            case "courier":
                return "courier new";
            default:
                return lower;
        }
    }

    private static Map<String, Family> load() {
        Map<String, Family> result = new HashMap<>();
        try (InputStream raw = DocxFontMetrics.class.getResourceAsStream(RESOURCE)) {
            if (raw == null) {
                return result;
            }
            try (DataInputStream in = new DataInputStream(
                    new BufferedInputStream(new GZIPInputStream(raw)))) {
                if (!"DTFM1".equals(in.readUTF())) {
                    return result;
                }
                int familyCount = in.readInt();
                for (int f = 0; f < familyCount; f++) {
                    String name = in.readUTF();
                    StyleTable[] styles = new StyleTable[4];
                    for (int s = 0; s < 4; s++) {
                        int defaultAdvance = in.readInt();
                        int count = in.readInt();
                        Map<Integer, Integer> advances = new HashMap<>(count * 2);
                        for (int i = 0; i < count; i++) {
                            advances.put(in.readInt(), in.readInt());
                        }
                        styles[s] = new StyleTable(defaultAdvance, advances);
                    }
                    result.put(canonical(name), new Family(styles));
                }
            }
        } catch (IOException exception) {
            // Без таблицы метрик работает резервный расчёт через системный шрифт.
        }
        return result;
    }

    private record Family(StyleTable[] styles) {
    }

    private static final class StyleTable {
        private final int defaultAdvance;
        private final Map<Integer, Integer> advances;

        private StyleTable(int defaultAdvance, Map<Integer, Integer> advances) {
            this.defaultAdvance = defaultAdvance;
            this.advances = advances;
        }

        private int advance(int codePoint) {
            Integer value = advances.get(codePoint);
            return value != null ? value : defaultAdvance;
        }
    }
}
