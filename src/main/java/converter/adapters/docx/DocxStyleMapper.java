package converter.adapters.docx;

import converter.domain.table.BorderSide;
import converter.domain.table.CellBorders;
import converter.domain.text.TextAlignment;
import converter.domain.text.TextStyle;
import converter.domain.text.VerticalAlignment;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcBorders;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTextDirection;

import java.math.BigInteger;

/** Переносит доменные стили текста, выравнивания и рамок в объекты POI. */
final class DocxStyleMapper {

    private DocxStyleMapper() {
    }

    static void applyStyle(XWPFRun run, TextStyle style) {
        run.setFontFamily(style.fontName());
        // Дробный размер сохраняем в полупунктах: округление до целого пункта
        // делает строку выше PDF и приводит к обрезке текста.
        run.setFontSize(style.fontSize());
        run.setBold(style.bold());
        run.setItalic(style.italic());
        run.setColor(style.color() == null ? TextStyle.DEFAULT_COLOR : style.color());
    }

    /**
     * Начертание знака абзаца: от него Word берёт размер маркера списка.
     * Без этого нумерация рисуется дефолтным кеглем (11 pt) вместо PDF-шного.
     */
    static void applyMarkStyle(XWPFParagraph paragraph, TextStyle style) {
        if (style == null) {
            return;
        }
        var ppr = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr()
                : paragraph.getCTP().addNewPPr();
        int halfPoints = Math.max(2, Math.round(style.fontSize() * 2f));
        String xml = "<w:rPr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:rFonts w:ascii=\"" + escape(style.fontName()) + "\" w:hAnsi=\""
                + escape(style.fontName()) + "\" w:cs=\"" + escape(style.fontName())
                + "\" w:eastAsia=\"" + escape(style.fontName()) + "\"/>"
                + "<w:sz w:val=\"" + halfPoints + "\"/><w:szCs w:val=\"" + halfPoints + "\"/></w:rPr>";
        try {
            var parsed = org.apache.xmlbeans.XmlObject.Factory.parse(xml);
            try (var target = ppr.newCursor(); var source = parsed.newCursor()) {
                target.toEndToken();
                source.toFirstChild();
                source.copyXml(target);
            }
        } catch (Exception exception) {
            // без начертания знака абзаца маркер будет дефолтного размера
        }
    }

    private static String escape(String value) {
        return value == null ? "Arial" : value.replace("&", "&amp;").replace("\"", "&quot;");
    }

    static ParagraphAlignment alignment(TextAlignment alignment) {
        return switch (alignment) {
            case CENTER -> ParagraphAlignment.CENTER;
            case RIGHT -> ParagraphAlignment.RIGHT;
            default -> ParagraphAlignment.LEFT;
        };
    }

    static XWPFTableCell.XWPFVertAlign verticalAlignment(VerticalAlignment alignment) {
        return switch (alignment) {
            case CENTER -> XWPFTableCell.XWPFVertAlign.CENTER;
            case BOTTOM -> XWPFTableCell.XWPFVertAlign.BOTTOM;
            default -> XWPFTableCell.XWPFVertAlign.TOP;
        };
    }

    /** Поворот текста в ячейке → направление текста DOCX; null для обычного текста. */
    static STTextDirection.Enum textDirection(int orientation) {
        return switch (orientation) {
            case 90 -> STTextDirection.BT_LR;
            case 270 -> STTextDirection.TB_RL;
            default -> null;
        };
    }

    /** Рамки ячейки по стилю из PDF: невидимые стороны остаются невидимыми. */
    static void applyBorders(XWPFTableCell cell, CellBorders borders) {
        if (borders == null) {
            return;
        }
        CTTc tc = cell.getCTTc();
        CTTcPr properties = tc.isSetTcPr() ? tc.getTcPr() : tc.addNewTcPr();
        CTTcBorders tcBorders = properties.isSetTcBorders()
                ? properties.getTcBorders()
                : properties.addNewTcBorders();
        applyBorderSide(tcBorders.isSetTop() ? tcBorders.getTop() : tcBorders.addNewTop(),
                borders.top());
        applyBorderSide(tcBorders.isSetRight() ? tcBorders.getRight() : tcBorders.addNewRight(),
                borders.right());
        applyBorderSide(tcBorders.isSetBottom() ? tcBorders.getBottom() : tcBorders.addNewBottom(),
                borders.bottom());
        applyBorderSide(tcBorders.isSetLeft() ? tcBorders.getLeft() : tcBorders.addNewLeft(),
                borders.left());
    }

    private static void applyBorderSide(CTBorder border, BorderSide side) {
        if (side == null || !side.visible()) {
            border.setVal(STBorder.NIL);
            return;
        }
        border.setVal(STBorder.SINGLE);
        border.setSz(BigInteger.valueOf(Math.max(2, Math.round(side.width() * 8f))));
        border.setSpace(BigInteger.ZERO);
        border.setColor(side.color() == null ? "000000" : side.color().replace("#", ""));
    }

    static void setNilBorder(CTBorder border) {
        border.setVal(STBorder.NIL);
    }
}
