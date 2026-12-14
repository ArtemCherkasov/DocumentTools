package converter.adapters.docx;

import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;

/** Элемент страницы DOCX: таблица или блок текста с габаритом. */
record DocxPageItem(float[] box, TableGraph table, TextBlock block) {
}
