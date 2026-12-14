package converter.adapters.docx;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDrawing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;

/** Низкоуровневые помощники работы с XML DOCX. */
final class DocxXmlHelper {

    private DocxXmlHelper() {
    }

    /** Секция тела документа: существующая или созданная. */
    static CTSectPr bodySection(XWPFDocument document) {
        return document.getDocument().getBody().isSetSectPr()
                ? document.getDocument().getBody().getSectPr()
                : document.getDocument().getBody().addNewSectPr();
    }

    /** Копирует разобранный XML внутрь drawing (используется для плавающих картинок). */
    static void copyInto(CTDrawing drawing, String xml) {
        try {
            XmlObject parsed = XmlObject.Factory.parse(xml);
            XmlCursor source = parsed.newCursor();
            XmlCursor target = drawing.newCursor();
            try {
                source.toFirstChild();
                target.toEndToken();
                source.copyXml(target);
            } finally {
                source.close();
                target.close();
            }
        } catch (Exception exception) {
            // если не удалось — картинка просто не добавится
        }
    }
}
