package converter.adapters.docx;

import converter.domain.text.TextStyle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверяет, что ширины текста берутся из встроенной таблицы метрик и не
 * зависят от шрифтов, установленных в системе.
 */
class DocxFontMetricsTest {

    @Test
    void measuresStandardFontFromBundledTable() {
        // Arial, "AV", 10 pt: значение из ресурса font-widths.bin.gz.
        float width = DocxFontMetrics.textWidth("AV", new TextStyle("Arial", 10f, false, false));
        assertEquals(13.340f, width, 0.005f);
    }

    @Test
    void supportsAliasesAndCyrillic() {
        float helvetica = DocxFontMetrics.textWidth("AV", new TextStyle("Helvetica", 10f, false, false));
        float arial = DocxFontMetrics.textWidth("AV", new TextStyle("Arial", 10f, false, false));
        assertEquals(arial, helvetica, 0.0001f);

        float cyrillic = DocxFontMetrics.textWidth("ПОЛИС-ОФЕРТА",
                new TextStyle("Arial Narrow", 8f, false, false));
        assertTrue(cyrillic > 0f);
    }
}
