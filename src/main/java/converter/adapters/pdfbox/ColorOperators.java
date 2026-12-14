package converter.adapters.pdfbox;

import org.apache.pdfbox.contentstream.PDFStreamEngine;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingColor;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingColorN;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingColorSpace;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingDeviceCMYKColor;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingDeviceGrayColor;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingDeviceRGBColor;
import org.apache.pdfbox.contentstream.operator.color.SetStrokingColor;
import org.apache.pdfbox.contentstream.operator.color.SetStrokingColorN;
import org.apache.pdfbox.contentstream.operator.color.SetStrokingColorSpace;
import org.apache.pdfbox.contentstream.operator.color.SetStrokingDeviceCMYKColor;
import org.apache.pdfbox.contentstream.operator.color.SetStrokingDeviceGrayColor;
import org.apache.pdfbox.contentstream.operator.color.SetStrokingDeviceRGBColor;

/**
 * Регистрирует в движке PDFBox операторы цвета, чтобы в графическом состоянии
 * были настоящие цвета текста и линий (по умолчанию движок их не разбирает).
 */
final class ColorOperators {

    private ColorOperators() {
    }

    static void register(PDFStreamEngine engine) {
        engine.addOperator(new SetStrokingColor(engine));
        engine.addOperator(new SetStrokingColorN(engine));
        engine.addOperator(new SetStrokingColorSpace(engine));
        engine.addOperator(new SetStrokingDeviceCMYKColor(engine));
        engine.addOperator(new SetStrokingDeviceGrayColor(engine));
        engine.addOperator(new SetStrokingDeviceRGBColor(engine));
        engine.addOperator(new SetNonStrokingColor(engine));
        engine.addOperator(new SetNonStrokingColorN(engine));
        engine.addOperator(new SetNonStrokingColorSpace(engine));
        engine.addOperator(new SetNonStrokingDeviceCMYKColor(engine));
        engine.addOperator(new SetNonStrokingDeviceGrayColor(engine));
        engine.addOperator(new SetNonStrokingDeviceRGBColor(engine));
    }
}
