package converter.adapters.docx;

import converter.domain.table.TableCell;
import converter.domain.text.Numbering;
import converter.domain.text.TextAlignment;
import converter.domain.text.TextBlock;
import converter.domain.text.TextLine;
import converter.domain.text.TextSegment;
import converter.domain.text.TextSpan;
import converter.domain.text.TextStyle;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTFramePr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTabs;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTextDirection;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STHAnchor;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTabJc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTextDirection;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STVAnchor;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STWrap;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Текст DOCX: абзацы вне таблиц в потоке и содержимое ячеек. */
final class DocxTextRenderer {

    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    private DocxTextRenderer() {
    }

    /** Фрагмент строки в потоке: сегмент, запасной стиль, нумерация и его Y. */
    record FlowPiece(TextSegment segment, TextStyle style, Numbering numbering, float top) {
    }

    /** Пустой абзац минимальной высоты: разделитель между соседними таблицами. */
    static void addThinParagraph(XWPFDocument document) {
        addSpacer(document, DocxUnits.toTwips(DocxUnits.MIN_LINE_HEIGHT));
    }

    /** Пустой абзац заданной высоты: опускает поток до координаты PDF. */
    static void addSpacer(XWPFDocument document, int twips) {
        if (twips <= 0) {
            return;
        }
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBetween(twips / (float) DocxUnits.POINTS_TO_TWIPS,
                LineSpacingRule.EXACT);
    }

    /** Разрыв колонки: следующий текст пойдёт в следующую колонку секции. */
    static void addColumnBreak(XWPFDocument document) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBetween(DocxUnits.MIN_LINE_HEIGHT, LineSpacingRule.EXACT);
        paragraph.createRun().addBreak(BreakType.COLUMN);
    }

    /**
     * Строка текста вне таблицы — один абзац в потоке. Соседние по вертикали
     * фрагменты (колонки без рамок) разделяются табуляциями с координатами
     * из PDF, поэтому текст не перекрывается и не сдвигает страницу.
     */
    static void addFlowRow(XWPFDocument document, List<FlowPiece> pieces, float originX,
                           float areaRight, float rowTop, int lineHeightTwips,
                           DocxNumbering numbering) {
        if (pieces.isEmpty()) {
            return;
        }
        List<FlowPiece> ordered = new ArrayList<>(pieces);
        ordered.sort(Comparator.comparingDouble(piece -> piece.segment().left()));
        XWPFParagraph paragraph = document.createParagraph();
        prepareExactParagraph(paragraph, lineHeightTwips);
        FlowPiece first = ordered.get(0);
        FlowPiece last = ordered.get(ordered.size() - 1);
        paragraph.setAlignment(DocxStyleMapper.alignment(first.segment().alignment()));
        paragraph.setIndentationLeft(Math.max(0,
                DocxUnits.toTwips(first.segment().left() - originX)));
        paragraph.setIndentationRight(Math.max(0,
                DocxUnits.toTwips(areaRight - last.segment().right()))
                - DocxUnits.CELL_OVERFLOW_SLACK_TWIPS);
        if (ordered.size() > 1) {
            paragraph.setAlignment(ParagraphAlignment.LEFT);
            addTabStops(paragraph, ordered, originX);
        }
        for (int i = 0; i < ordered.size(); i++) {
            if (i > 0) {
                XWPFRun tab = paragraph.createRun();
                DocxStyleMapper.applyStyle(tab, ordered.get(i - 1).style());
                tab.setText("\t");
            }
            FlowPiece piece = ordered.get(i);
            if (ordered.size() > 1 && piece.numbering() != null) {
                XWPFRun label = paragraph.createRun();
                DocxStyleMapper.applyStyle(label, piece.style());
                label.setText(piece.numbering().label());
            }
            int shift = Math.max(0, Math.round((rowTop - piece.top()) * 2f));
            addSegmentRuns(paragraph, piece.segment(), piece.style(),
                    piece.segment().right() - piece.segment().left(), shift);
        }
        Numbering item = null;
        if (ordered.size() == 1) {
            item = ordered.get(0).numbering();
        }
        DocxStyleMapper.applyMarkStyle(paragraph, first.style());
        applyNumbering(paragraph, item, numbering);
    }

    private static void addTabStops(XWPFParagraph paragraph, List<FlowPiece> pieces, float originX) {
        var ppr = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr()
                : paragraph.getCTP().addNewPPr();
        CTTabs tabs = ppr.isSetTabs() ? ppr.getTabs() : ppr.addNewTabs();
        for (int i = 1; i < pieces.size(); i++) {
            TextSegment segment = pieces.get(i).segment();
            boolean right = segment.alignment() == TextAlignment.RIGHT;
            int position = Math.max(1, DocxUnits.toTwips(
                    (right ? segment.right() : segment.left()) - originX));
            var tab = tabs.addNewTab();
            tab.setVal(right ? STTabJc.RIGHT : STTabJc.LEFT);
            tab.setPos(BigInteger.valueOf(position));
        }
    }

    private static void prepareExactParagraph(XWPFParagraph paragraph, int lineHeightTwips) {
        var ppr = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr()
                : paragraph.getCTP().addNewPPr();
        var spacing = ppr.isSetSpacing() ? ppr.getSpacing() : ppr.addNewSpacing();
        spacing.setBefore(BigInteger.ZERO);
        spacing.setAfter(BigInteger.ZERO);
        spacing.setLine(BigInteger.valueOf(Math.max(1, lineHeightTwips)));
        spacing.setLineRule(STLineSpacingRule.EXACT);
    }

    /** Максимальный кегль среди стилей строки (для межстрочного интервала). */
    static float maxFontSize(List<FlowPiece> pieces) {
        float max = 0f;
        for (FlowPiece piece : pieces) {
            if (piece.style() != null) {
                max = Math.max(max, piece.style().fontSize());
            }
            for (TextSpan span : piece.segment().spans()) {
                max = Math.max(max, span.style().fontSize());
            }
        }
        return max <= 0f ? 10f : max;
    }

    /** Запасной вариант для повёрнутого текста вне таблиц — абзац-рамка. */
    static void addTextBlock(XWPFDocument document, TextBlock block, DocxNumbering numbering) {
        for (TextLine line : block.getLines()) {
            TextStyle style = line.style() == null ? TextStyle.DEFAULT : line.style();
            List<TextSegment> segments = line.segments().isEmpty()
                    ? List.of(new TextSegment(line.text(), line.left(), line.top(),
                            line.right(), line.bottom(), TextAlignment.LEFT))
                    : line.segments();
            Numbering item = line.numbering();
            for (TextSegment segment : segments) {
                addAbsoluteSegment(document, segment, style, item, numbering);
                item = null;
            }
        }
    }

    /** Один фрагмент строки отдельным абзацем-рамкой в координатах PDF. */
    private static void addAbsoluteSegment(XWPFDocument document, TextSegment segment,
                                           TextStyle style, Numbering item, DocxNumbering numbering) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.setSpacingBefore(0);
        paragraph.setSpacingAfter(0);
        paragraph.setSpacingBetween(maxFontSize(segment, style) * 1.15f,
                LineSpacingRule.EXACT);
        paragraph.setIndentationLeft(0);
        paragraph.setAlignment(DocxStyleMapper.alignment(segment.alignment()));
        float targetWidth = item == null ? segment.right() - segment.left() : 0f;
        addSegmentRuns(paragraph, segment, style, targetWidth);
        if (item != null && numbering != null) {
            numbering.apply(paragraph, item);
        }
        var paragraphProperties = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr()
                : paragraph.getCTP().addNewPPr();
        CTFramePr frame = paragraphProperties.isSetFramePr()
                ? paragraphProperties.getFramePr()
                : paragraphProperties.addNewFramePr();
        frame.setWrap(STWrap.NONE);
        frame.setHAnchor(STHAnchor.PAGE);
        frame.setVAnchor(STVAnchor.PAGE);
        if (segment.alignment() == TextAlignment.RIGHT) {
            int widthTwips = Math.max(1, DocxUnits.toTwips(
                    Math.max(1f, segment.right() - segment.left()) + 2f));
            int rightTwips = DocxUnits.toTwips(segment.right());
            frame.setW(BigInteger.valueOf(widthTwips));
            frame.setX(BigInteger.valueOf(Math.max(0, rightTwips - widthTwips)));
        } else {
            frame.setX(BigInteger.valueOf(Math.max(0, DocxUnits.toTwips(segment.left()))));
        }
        frame.setY(BigInteger.valueOf(Math.max(0, DocxUnits.toTwips(segment.top()))));
        frame.setHSpace(BigInteger.ZERO);
        frame.setVSpace(BigInteger.ZERO);
        frame.setAnchorLock(true);
    }

    /** Текст сегмента по участкам начертания с подгонкой ширины под PDF. */
    private static void addSegmentRuns(XWPFParagraph paragraph, TextSegment segment,
                                       TextStyle fallback, float targetWidth) {
        addSegmentRuns(paragraph, segment, fallback, targetWidth, 0);
    }

    private static void addSegmentRuns(XWPFParagraph paragraph, TextSegment segment,
                                       TextStyle fallback, float targetWidth,
                                       int textPosition) {
        List<TextSpan> spans = segment.spans().isEmpty()
                ? List.of(new TextSpan(segment.text(), fallback))
                : segment.spans();
        float natural = 0f;
        for (TextSpan span : spans) {
            natural += textWidth(span.text(), span.style());
        }
        int scale = 0;
        if (targetWidth > 0f && natural > 0f) {
            int candidate = Math.round(100f * targetWidth / natural);
            if (candidate >= 50 && candidate <= 150 && Math.abs(candidate - 100) >= 1) {
                scale = candidate;
            }
        }
        for (TextSpan span : spans) {
            XWPFRun run = segment.link() == null
                    ? paragraph.createRun()
                    : paragraph.createHyperlinkRun(segment.link());
            DocxStyleMapper.applyStyle(run, span.style());
            run.setText(span.text());
            if (textPosition != 0) {
                run.setTextPosition(textPosition);
            }
            applyScale(run, scale);
        }
    }

    private static void applyScale(XWPFRun run, int scale) {
        if (scale == 0) {
            return;
        }
        CTRPr properties = run.getCTR().isSetRPr()
                ? run.getCTR().getRPr()
                : run.getCTR().addNewRPr();
        var textScale = properties.sizeOfWArray() > 0
                ? properties.getWArray(0)
                : properties.addNewW();
        textScale.setVal(BigInteger.valueOf(scale));
    }

    private static float maxFontSize(TextSegment segment, TextStyle fallback) {
        float max = fallback == null ? 10f : fallback.fontSize();
        for (TextSpan span : segment.spans()) {
            max = Math.max(max, span.style().fontSize());
        }
        return max;
    }

    private static void applyNumbering(XWPFParagraph paragraph, Numbering item,
                                       DocxNumbering numbering) {
        if (item != null && numbering != null) {
            numbering.apply(paragraph, item);
        }
    }

    /**
     * Межстрочный интервал в ячейке: Word-интервал “множитель” (lineRule=auto),
     * подобранный так, чтобы строки PDF заполняли высоту строки таблицы.
     * Одинарный интервал Word для большинства шрифтов ≈ 1.15 кегля (Arial,
     * Arial Narrow и др.), поэтому множитель считается от этой величины.
     */
    private static int lineSpacingUnits(TableCell block, TextStyle style, int lineCount) {
        boolean vertical = block.getTextOrientation() == 90 || block.getTextOrientation() == 270;
        float available = vertical ? block.bounds().width() : block.bounds().height();
        float pitch = available / Math.max(1, lineCount);
        pitch = Math.min(pitch, style.fontSize() * 1.15f);
        pitch = Math.max(1f, pitch);
        float single = style.fontSize() * 1.15f;
        int units = (int) Math.floor(240f * pitch / single);
        return Math.max(20, Math.min(240, units));
    }

    /** Переносит строки текста, начертание, поворот и выравнивание в ячейку DOCX. */
    static void fillCell(XWPFTableCell cell, TableCell block, DocxNumbering numbering) {
        cell.setVerticalAlignment(DocxStyleMapper.verticalAlignment(block.getVerticalAlignment()));

        TextStyle style = block.getTextStyle() == null ? TextStyle.DEFAULT : block.getTextStyle();
        STTextDirection.Enum direction = DocxStyleMapper.textDirection(block.getTextOrientation());
        if (direction != null) {
            CTTcPr properties = cell.getCTTc().isSetTcPr()
                    ? cell.getCTTc().getTcPr()
                    : cell.getCTTc().addNewTcPr();
            CTTextDirection textDirection = properties.isSetTextDirection()
                    ? properties.getTextDirection()
                    : properties.addNewTextDirection();
            textDirection.setVal(direction);
        }

        List<String> lines = block.getText();
        if (lines.isEmpty()) {
            return;
        }

        while (cell.getParagraphs().size() > 0) {
            cell.removeParagraph(0);
        }
        ParagraphAlignment alignment = DocxStyleMapper.alignment(block.getTextAlignment());
        int spacingUnits = lineSpacingUnits(block, style, lines.size());
        for (int i = 0; i < lines.size(); i++) {
            XWPFParagraph paragraph = cell.addParagraph();
            var paragraphProperties = paragraph.getCTP().isSetPPr()
                    ? paragraph.getCTP().getPPr()
                    : paragraph.getCTP().addNewPPr();
            CTSpacing spacing = paragraphProperties.isSetSpacing()
                    ? paragraphProperties.getSpacing()
                    : paragraphProperties.addNewSpacing();
            spacing.setBefore(BigInteger.ZERO);
            spacing.setAfter(BigInteger.ZERO);
            spacing.setLine(BigInteger.valueOf(spacingUnits));
            spacing.setLineRule(STLineSpacingRule.AUTO);
            paragraph.setAlignment(alignment);
            TextLine line = block.textLineAt(i);
            Numbering item = line == null ? null : line.numbering();
            if (line != null && block.getTextOrientation() == 0
                    && (line.segments().size() > 1 || hasLink(line))) {
                paragraph.setAlignment(ParagraphAlignment.LEFT);
                applyIndents(paragraph, block, line);
                addSegmentedText(paragraph, line, style, block.bounds().left());
            } else {
                applyIndents(paragraph, block, line);
                TextSegment single = line != null && line.segments().size() == 1
                        ? line.segments().get(0) : null;
                float targetWidth = item == null ? block.textWidthAt(i) : 0f;
                if (single != null && !single.spans().isEmpty()) {
                    addSegmentRuns(paragraph, single, style, targetWidth);
                } else {
                    addText(paragraph, lines.get(i), style, targetWidth);
                }
            }
            if (item != null && numbering != null) {
                DocxStyleMapper.applyMarkStyle(paragraph, style);
                numbering.apply(paragraph, item);
            }
        }
    }

    /** Есть ли в строке сегмент-ссылка. */
    private static boolean hasLink(TextLine line) {
        for (TextSegment segment : line.segments()) {
            if (segment.link() != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Отступы абзаца под положение строки в PDF (как в эталоне). Для узких
     * колонок допускаем отрицательный правый отступ, иначе Word не влезет
     * в ширину и перенесёт часть строки.
     */
    private static void applyIndents(XWPFParagraph paragraph, TableCell block, TextLine line) {
        if (line == null) {
            if (block.getTextAlignment() == TextAlignment.LEFT) {
                paragraph.setIndentationLeft(DocxUnits.CELL_TEXT_INSET_TWIPS);
            } else if (block.getTextAlignment() == TextAlignment.RIGHT) {
                paragraph.setIndentationRight(DocxUnits.CELL_TEXT_INSET_TWIPS);
            }
            return;
        }
        boolean vertical = block.getTextOrientation() == 90 || block.getTextOrientation() == 270;
        float cellStart = vertical ? block.bounds().top() : block.bounds().left();
        float cellEnd = vertical ? block.bounds().bottom() : block.bounds().right();
        float textStart = vertical ? line.top() : line.left();
        float textEnd = vertical ? line.bottom() : line.right();
        float cellSize = cellEnd - cellStart;
        float target = textEnd - textStart;
        if (block.getTextAlignment() == TextAlignment.CENTER) {
            int half = DocxUnits.CELL_OVERFLOW_SLACK_TWIPS / 2;
            paragraph.setIndentationLeft(-half);
            paragraph.setIndentationRight(-half);
            return;
        }
        if (block.getTextAlignment() == TextAlignment.RIGHT) {
            int rightIndent = Math.max(0, Math.round((cellEnd - textEnd) * DocxUnits.POINTS_TO_TWIPS));
            int leftIndent = 0;
            float available = cellSize - rightIndent / (float) DocxUnits.POINTS_TO_TWIPS;
            if (target > available) {
                leftIndent = Math.round((available - target) * DocxUnits.POINTS_TO_TWIPS);
            }
            paragraph.setIndentationLeft(leftIndent - DocxUnits.CELL_OVERFLOW_SLACK_TWIPS);
            paragraph.setIndentationRight(rightIndent);
            return;
        }
        int leftIndent = Math.max(0, Math.round((textStart - cellStart) * DocxUnits.POINTS_TO_TWIPS));
        int rightIndent = 0;
        float available = cellSize - leftIndent / (float) DocxUnits.POINTS_TO_TWIPS;
        if (target > available) {
            rightIndent = Math.round((available - target) * DocxUnits.POINTS_TO_TWIPS);
        }
        paragraph.setIndentationLeft(leftIndent);
        paragraph.setIndentationRight(rightIndent - DocxUnits.CELL_OVERFLOW_SLACK_TWIPS);
    }

    /**
     * Строка ячейки из нескольких колонок: между фрагментами ставятся табуляции
     * с позициями из PDF, поэтому текст не слипается и не сдвигается.
     */
    private static void addSegmentedText(XWPFParagraph paragraph, TextLine line,
                                         TextStyle style, float cellLeft) {
        var paragraphProperties = paragraph.getCTP().isSetPPr()
                ? paragraph.getCTP().getPPr()
                : paragraph.getCTP().addNewPPr();
        var tabs = paragraphProperties.isSetTabs()
                ? paragraphProperties.getTabs()
                : paragraphProperties.addNewTabs();
        List<TextSegment> segments = line.segments();
        for (int i = 1; i < segments.size(); i++) {
            int position = Math.max(1,
                    Math.round((segments.get(i).left() - cellLeft) * DocxUnits.POINTS_TO_TWIPS));
            var tab = tabs.addNewTab();
            tab.setVal(STTabJc.LEFT);
            tab.setPos(BigInteger.valueOf(position));
        }
        for (int i = 0; i < segments.size(); i++) {
            if (i > 0) {
                XWPFRun tabRun = paragraph.createRun();
                DocxStyleMapper.applyStyle(tabRun, style);
                tabRun.setText("\t");
            }
            TextSegment segment = segments.get(i);
            addSegmentRuns(paragraph, segment, style, segment.right() - segment.left());
        }
    }

    private static void addText(XWPFParagraph paragraph, String text, TextStyle style,
                                float targetWidth) {
        addText(paragraph, text, style, targetWidth, null);
    }

    /**
     * Добавляет текст с подгонкой ширины под PDF. Word не знает исходного
     * выравнивания по ширине колонки, поэтому масштабируем текст по горизонтали
     * ({@code w:w}): правый край строки тогда совпадает с оригиналом.
     * Текст со ссылкой оборачивается в {@code w:hyperlink}.
     */
    private static void addText(XWPFParagraph paragraph, String text, TextStyle style,
                                float targetWidth, String link) {
        XWPFRun run = link == null ? paragraph.createRun() : paragraph.createHyperlinkRun(link);
        DocxStyleMapper.applyStyle(run, style);
        run.setText(text);
        if (targetWidth <= 0f || text.isBlank()) {
            return;
        }
        float natural = textWidth(text, style);
        if (natural <= 0f) {
            return;
        }
        int scale = Math.round(100f * targetWidth / natural);
        if (scale < 50 || scale > 150 || Math.abs(scale - 100) < 1) {
            return;
        }
        CTRPr properties = run.getCTR().isSetRPr()
                ? run.getCTR().getRPr()
                : run.getCTR().addNewRPr();
        var textScale = properties.sizeOfWArray() > 0
                ? properties.getWArray(0)
                : properties.addNewW();
        textScale.setVal(BigInteger.valueOf(scale));
    }

    /** Ширина текста в пунктах для гарнитуры и размера из PDF. */
    private static float textWidth(String text, TextStyle style) {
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
}
