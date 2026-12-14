package converter.adapters.pdfbox;

import converter.domain.text.TextStyle;

import java.util.Locale;

/** Приводит имя шрифта из PDF к имени, которое понимает Word. */
public final class FontNames {

    private FontNames() {
    }

    public static String clean(String pdfName) {
        if (pdfName == null || pdfName.isBlank()) {
            return TextStyle.DEFAULT.fontName();
        }
        String name = pdfName;
        int plus = name.indexOf('+');
        if (plus >= 0) {
            // префикс подмножества шрифта: ABCDEF+Arial
            name = name.substring(plus + 1);
        }
        if (isGeneric(name)) {
            // Служебное имя подмножества: F1, C2_0 и т.п. — берём безопасный sans-serif.
            return TextStyle.DEFAULT.fontName();
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("webdings") || lower.contains("wingdings")) {
            return lower.contains("wingdings") ? "Wingdings" : "Webdings";
        }
        if (lower.contains("arial")) {
            return lower.contains("narrow") ? "Arial Narrow" : "Arial";
        }
        if (lower.contains("times")) {
            return "Times New Roman";
        }
        if (lower.contains("courier")) {
            return "Courier New";
        }
        if (lower.contains("calibri")) {
            return "Calibri";
        }
        if (lower.contains("cambria")) {
            return "Cambria";
        }
        if (lower.contains("helvetica")) {
            return "Arial";
        }
        if (lower.contains("grotesk") || lower.contains("grotesque") || lower.contains("sans")) {
            return "Arial";
        }
        if (lower.contains("serif")) {
            return "Times New Roman";
        }
        return name.replace('_', ' ')
                .replaceAll("(?i)^EX CFF ", "")
                .replaceAll("(?i)[- ]?(Bold|Italic|Oblique|Regular)", "")
                .trim();
    }

    private static boolean isGeneric(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.matches("f\\d+")
                || lower.matches("c\\d+(_\\d+)?")
                || lower.matches("cidfont.*")
                || lower.matches("font\\d*")
                || lower.matches("tt\\d+");
    }
}
