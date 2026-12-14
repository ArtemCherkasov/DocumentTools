package converter.adapters.docx;

import converter.domain.text.Numbering;
import org.apache.poi.xwpf.usermodel.XWPFAbstractNum;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFNum;
import org.apache.poi.xwpf.usermodel.XWPFNumbering;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTNum;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTNumLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTNumPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Нумерация абзацев DOCX ({@code w:numPr}). Для пунктов с номером создаётся
 * отдельный список с буквальным текстом номера в {@code w:lvlText}: Word
 * показывает ровно тот номер, что был в PDF, не завися от счётчиков. Для
 * маркеров списков — один список на каждый символ маркера.
 */
final class DocxNumbering {

    private static final String NAMESPACE =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final int MAX_LEVELS = 9;

    private final XWPFNumbering numbering;
    private final Map<String, BigInteger> bullets = new HashMap<>();
    private final Map<String, BigInteger> decimalNumbers = new HashMap<>();
    private final BigInteger decimalAbstract;
    private BigInteger nextAbstractId = BigInteger.ZERO;
    private BigInteger nextNumId = BigInteger.ONE;

    DocxNumbering(XWPFDocument document) {
        numbering = document.createNumbering();
        decimalAbstract = createDecimalAbstract();
    }

    /** Применяет нумерацию к абзацу: уровень и номер списка в {@code w:numPr}. */
    void apply(XWPFParagraph paragraph, Numbering item) {
        BigInteger numId = item.bullet() ? bullet(item.marker()) : decimal(item.values());
        if (numId == null) {
            return;
        }
        CTPPr properties = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr()
                : paragraph.getCTP().addNewPPr();
        CTNumPr numPr = properties.isSetNumPr()
                ? properties.getNumPr()
                : properties.addNewNumPr();
        numPr.addNewIlvl().setVal(BigInteger.valueOf(item.level()));
        numPr.addNewNumId().setVal(numId);
    }

    /** Список с маркером: отдельное определение на каждый символ. */
    private BigInteger bullet(String marker) {
        String glyph = marker == null || marker.isBlank() ? "•" : marker;
        return bullets.computeIfAbsent(glyph, this::createBulletNum);
    }

    private BigInteger createBulletNum(String glyph) {
        CTAbstractNum abstractNum = CTAbstractNum.Factory.newInstance();
        abstractNum.setAbstractNumId(nextAbstractId());
        CTLvl level = abstractNum.addNewLvl();
        level.setIlvl(BigInteger.ZERO);
        level.addNewStart().setVal(BigInteger.ONE);
        level.addNewNumFmt().setVal(STNumberFormat.BULLET);
        addSpaceSuffix(level);
        level.addNewLvlText().setVal(glyph);
        BigInteger abstractId = numbering.addAbstractNum(new XWPFAbstractNum(abstractNum));
        BigInteger numId = nextNumId();
        numbering.addNum(abstractId, numId);
        return numId;
    }

    /**
     * Список с номером: номер задаётся буквально, поэтому счётчики не важны и
     * одинаковые номера («К19» дважды) отображаются одинаково.
     */
    private BigInteger decimal(List<Integer> values) {
        if (values.isEmpty()) {
            return null;
        }
        String text = numberText(values);
        return decimalNumbers.computeIfAbsent(text,
                value -> createDecimalNum(value, values.size() - 1));
    }

    private BigInteger createDecimalNum(String text, int level) {
        BigInteger numId = nextNumId();
        CTNum num = CTNum.Factory.newInstance();
        num.setNumId(numId);
        num.addNewAbstractNumId().setVal(decimalAbstract);
        CTNumLvl override = num.addNewLvlOverride();
        override.setIlvl(BigInteger.valueOf(level));
        override.addNewStartOverride().setVal(BigInteger.ONE);
        CTLvl overrideLevel = override.addNewLvl();
        overrideLevel.setIlvl(BigInteger.valueOf(level));
        overrideLevel.addNewStart().setVal(BigInteger.ONE);
        overrideLevel.addNewNumFmt().setVal(STNumberFormat.DECIMAL);
        addSpaceSuffix(overrideLevel);
        overrideLevel.addNewLvlText().setVal(text);
        numbering.addNum(new XWPFNum(num, numbering));
        return numId;
    }

    /** Текст номера с точкой на конце: [4, 1] → «4.1.». */
    private static String numberText(List<Integer> values) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                text.append('.');
            }
            text.append(values.get(i));
        }
        return text.append('.').toString();
    }

    /** Базовое определение многоуровневого списка, к которому привязаны номера. */
    private BigInteger createDecimalAbstract() {
        CTAbstractNum abstractNum = CTAbstractNum.Factory.newInstance();
        abstractNum.setAbstractNumId(nextAbstractId());
        for (int levelIndex = 0; levelIndex < MAX_LEVELS; levelIndex++) {
            CTLvl level = abstractNum.addNewLvl();
            level.setIlvl(BigInteger.valueOf(levelIndex));
            level.addNewStart().setVal(BigInteger.ONE);
            level.addNewNumFmt().setVal(STNumberFormat.DECIMAL);
            addSpaceSuffix(level);
            level.addNewLvlText().setVal(levelText(levelIndex));
        }
        return numbering.addAbstractNum(new XWPFAbstractNum(abstractNum));
    }

    /** Шаблон многоуровневого номера: 0 → «%1.», 1 → «%1.%2.» и т.д. */
    private static String levelText(int levelIndex) {
        StringBuilder pattern = new StringBuilder();
        for (int i = 0; i <= levelIndex; i++) {
            if (i > 0) {
                pattern.append('.');
            }
            pattern.append('%').append(i + 1);
        }
        return pattern.append('.').toString();
    }

    /**
     * Разделитель после номера — пробел. Тип {@code CTLevelSuffix} отсутствует
     * в lite-схеме POI, поэтому элемент добавляется как XML-фрагмент; порядок
     * {@code w:lvl} при этом сохраняется.
     */
    private static void addSpaceSuffix(CTLvl level) {
        try {
            XmlObject suffix = XmlObject.Factory.parse(
                    "<w:suff xmlns:w=\"" + NAMESPACE + "\" w:val=\"space\"/>");
            try (XmlCursor target = level.newCursor(); XmlCursor source = suffix.newCursor()) {
                target.toEndToken();
                source.toFirstChild();
                source.copyXml(target);
            }
        } catch (Exception exception) {
            // без разделителя Word поставит табуляцию — не критично
        }
    }

    private BigInteger nextAbstractId() {
        BigInteger id = nextAbstractId;
        nextAbstractId = nextAbstractId.add(BigInteger.ONE);
        return id;
    }

    private BigInteger nextNumId() {
        BigInteger id = nextNumId;
        nextNumId = nextNumId.add(BigInteger.ONE);
        return id;
    }
}
