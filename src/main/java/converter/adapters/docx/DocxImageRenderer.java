package converter.adapters.docx;

import converter.domain.image.PageImage;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDrawing;

import java.io.ByteArrayInputStream;
import java.util.Locale;

/** Плавающие изображения DOCX с координатами и размером из PDF. */
final class DocxImageRenderer {

    /** Идентификаторы плавающих картинок (wp:docPr@id), уникальные в документе. */
    private long nextImageId = 1;

    /**
     * Картинка как плавающий объект: точные координаты и размер из PDF, текст
     * всегда сверху. XML собирается строкой, потому что poi-ooxml-lite не
     * отдаёт булевы атрибуты wp:anchor (без simplePos Word ругается на файл).
     */
    void addImage(XWPFDocument document, PageImage image) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBetween(DocxUnits.MIN_LINE_HEIGHT, LineSpacingRule.EXACT);
        paragraph.setAlignment(ParagraphAlignment.LEFT);

        XWPFRun run = paragraph.createRun();
        try (ByteArrayInputStream in = new ByteArrayInputStream(image.png())) {
            run.addPicture(in, Document.PICTURE_TYPE_PNG, "image.png",
                    Units.toEMU(image.width()), Units.toEMU(image.height()));
        } catch (Exception exception) {
            return;
        }

        CTDrawing drawing = run.getCTR().getDrawingArray(0);
        String inlineXml = drawing.getInlineArray(0).xmlText();
        int graphicStart = inlineXml.indexOf("<a:graphic");
        int graphicEnd = inlineXml.indexOf("</a:graphic>");
        if (graphicStart < 0 || graphicEnd < 0) {
            return;
        }
        String graphic = inlineXml.substring(graphicStart,
                graphicEnd + "</a:graphic>".length());
        long id = nextImageId++;

        String anchorXml = String.format(Locale.US,
                "<wp:anchor xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" "
                + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" "
                + "xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\" "
                + "distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\" simplePos=\"0\" "
                + "relativeHeight=\"1\" behindDoc=\"1\" locked=\"1\" "
                + "layoutInCell=\"1\" allowOverlap=\"1\">"
                + "<wp:simplePos x=\"0\" y=\"0\"/>"
                + "<wp:positionH relativeFrom=\"page\"><wp:posOffset>%d</wp:posOffset></wp:positionH>"
                + "<wp:positionV relativeFrom=\"page\"><wp:posOffset>%d</wp:posOffset></wp:positionV>"
                + "<wp:extent cx=\"%d\" cy=\"%d\"/>"
                + "<wp:effectExtent l=\"0\" t=\"0\" r=\"0\" b=\"0\"/>"
                + "<wp:wrapNone/>"
                + "<wp:docPr id=\"%d\" name=\"image%d\"/>"
                + "<wp:cNvGraphicFramePr/>"
                + "%s</wp:anchor>",
                Units.toEMU(image.left()), Units.toEMU(image.top()),
                Units.toEMU(image.width()), Units.toEMU(image.height()),
                id, id, graphic);

        drawing.removeInline(0);
        DocxXmlHelper.copyInto(drawing, anchorXml);
    }
}
