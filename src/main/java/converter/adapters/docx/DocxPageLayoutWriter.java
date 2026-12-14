package converter.adapters.docx;

import converter.domain.geometry.PageGeometry;
import converter.domain.page.PageColumns;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STPageOrientation;

import java.math.BigInteger;
import java.util.List;

/** Размер, ориентация, поля и колонки секции DOCX по геометрии страницы PDF. */
final class DocxPageLayoutWriter {

    private static final String NAMESPACE =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private DocxPageLayoutWriter() {
    }

    static void applyPageLayout(CTSectPr section, PageGeometry layout) {
        applyPageLayout(section, layout, PageColumns.EMPTY);
    }

    static void applyPageLayout(CTSectPr section, PageGeometry layout, PageColumns columns) {
        CTPageSz size = section.isSetPgSz() ? section.getPgSz() : section.addNewPgSz();
        size.setW(BigInteger.valueOf(Math.round(layout.widthPoints() * DocxUnits.POINTS_TO_TWIPS)));
        size.setH(BigInteger.valueOf(Math.round(layout.heightPoints() * DocxUnits.POINTS_TO_TWIPS)));
        size.setOrient(layout.landscape() ? STPageOrientation.LANDSCAPE : STPageOrientation.PORTRAIT);

        // Нулевые поля: координаты PDF совпадают с координатами страницы.
        CTPageMar margins = section.isSetPgMar() ? section.getPgMar() : section.addNewPgMar();
        margins.setLeft(BigInteger.ZERO);
        margins.setRight(BigInteger.ZERO);
        margins.setTop(BigInteger.ZERO);
        margins.setBottom(BigInteger.ZERO);
        margins.setHeader(BigInteger.ZERO);
        margins.setFooter(BigInteger.ZERO);
        margins.setGutter(BigInteger.ZERO);

        applyColumns(section, margins, layout, columns);
    }

    /**
     * Многоколоночная секция: поля сужаются до области колонок, а ширины
     * колонок и промежутки берутся из PDF — поток абзацев ложится туда же,
     * где текст был в исходнике.
     */
    private static void applyColumns(CTSectPr section, CTPageMar margins, PageGeometry layout,
                                     PageColumns columns) {
        if (columns == null || !columns.multi()) {
            return;
        }
        List<PageColumns.Column> bands = columns.columns();
        PageColumns.Column first = bands.get(0);
        PageColumns.Column last = bands.get(bands.size() - 1);
        margins.setLeft(BigInteger.valueOf(Math.max(0, DocxUnits.toTwips(first.left()))));
        margins.setRight(BigInteger.valueOf(Math.max(0,
                DocxUnits.toTwips(layout.widthPoints() - last.right()))));

        StringBuilder xml = new StringBuilder("<w:cols xmlns:w=\"").append(NAMESPACE)
                .append("\" w:num=\"").append(bands.size())
                .append("\" w:equalWidth=\"0\" w:space=\"0\">");
        for (int i = 0; i < bands.size(); i++) {
            PageColumns.Column band = bands.get(i);
            xml.append("<w:col w:w=\"").append(Math.max(1,
                    DocxUnits.toTwips(band.width()))).append('"');
            if (i + 1 < bands.size()) {
                float space = Math.max(0f, bands.get(i + 1).left() - band.right());
                xml.append(" w:space=\"").append(DocxUnits.toTwips(space)).append('"');
            }
            xml.append("/>");
        }
        xml.append("</w:cols>");
        try {
            XmlObject parsed = XmlObject.Factory.parse(xml.toString());
            try (XmlCursor target = section.newCursor(); XmlCursor source = parsed.newCursor()) {
                target.toEndToken();
                source.toFirstChild();
                source.copyXml(target);
            }
        } catch (Exception exception) {
            // без колонок Word разложит текст в одну колонку — не критично
        }
    }
}
