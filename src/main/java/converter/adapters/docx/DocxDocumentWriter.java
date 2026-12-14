package converter.adapters.docx;

import converter.domain.image.PageImage;
import converter.domain.page.DocumentContent;
import converter.domain.page.PageColumns;
import converter.domain.page.PageContent;
import converter.domain.page.PageDecor;
import converter.domain.table.TableGraph;
import converter.domain.text.Numbering;
import converter.domain.text.TextAlignment;
import converter.domain.text.TextBlock;
import converter.domain.text.TextLine;
import converter.domain.text.TextSegment;
import converter.domain.text.TextStyle;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STHdrFtr;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Собирает DOCX по модели документа: страницы документа повторяют страницы
 * исходника (количество и ориентация). Текст идёт потоком абзацев с точными
 * координатами (табуляции, отступы, пустые абзацы-отступы), много­колоночные
 * страницы разбиваются на колонки Word с явными разрывами, таблицы — в потоке.
 * Картинки остаются плавающими ({@code wp:anchor}) с координатами из PDF.
 */
final class DocxDocumentWriter {

    /** Допуск объединения фрагментов соседних колонок в одну строку, пункты. */
    private static final float ROW_TOLERANCE = 8.0f;

    void write(OutputStream out, DocumentContent content) throws IOException {
        try (XWPFDocument document = new XWPFDocument()) {
            List<PageContent> pages = content.pages();
            DocxImageRenderer imageRenderer = new DocxImageRenderer();
            DocxNumbering numbering = new DocxNumbering(document);
            for (int page = 0; page < pages.size(); page++) {
                addPage(document, pages.get(page), page == pages.size() - 1, imageRenderer,
                        numbering);
            }
            document.write(out);
        }
    }

    /** Одна страница DOCX: картинки, текст и таблицы своей страницы, затем разрыв секции. */
    private static void addPage(XWPFDocument document, PageContent page, boolean last,
                                DocxImageRenderer imageRenderer, DocxNumbering numbering) {
        // Картинки добавляем первыми — тогда текст и таблицы лягут поверх них.
        List<PageImage> orderedImages = new ArrayList<>(page.images());
        orderedImages.sort(Comparator.comparingDouble(PageImage::top)
                .thenComparingDouble(PageImage::left));
        for (PageImage image : orderedImages) {
            try {
                imageRenderer.addImage(document, image);
            } catch (RuntimeException exception) {
                // битая картинка не должна ломать страницу
            }
        }
        int imageTwips = orderedImages.size()
                * DocxUnits.toTwips(DocxUnits.MIN_LINE_HEIGHT);

        // Повёрнутый текст вне таблиц — редкость; его оставляем рамкой.
        List<TextBlock> horizontal = new ArrayList<>();
        for (TextBlock block : page.textBlocks()) {
            if (block.getTextOrientation() == 0) {
                horizontal.add(block);
            } else {
                try {
                    DocxTextRenderer.addTextBlock(document, block, numbering);
                } catch (RuntimeException exception) {
                    // проблемный блок пропускаем
                }
            }
        }
        // Колонтитулы — плавающими абзацами-рамками с координатами PDF:
        // так они не уменьшают область тела (Word расширяет поля под
        // header/footer) и могут перекрываться, как в оригинале.
        for (TextBlock block : page.decor().header()) {
            try {
                DocxTextRenderer.addTextBlock(document, block, numbering);
            } catch (RuntimeException exception) {
                // проблемный колонтитул пропускаем
            }
        }
        for (TextBlock block : page.decor().footer()) {
            try {
                DocxTextRenderer.addTextBlock(document, block, numbering);
            } catch (RuntimeException exception) {
                // проблемный колонтитул пропускаем
            }
        }
        addSingleFlow(document, page, horizontal, numbering, imageTwips);

        XWPFParagraph end = document.createParagraph();
        end.setSpacingBefore(0);
        end.setSpacingAfter(0);
        end.setSpacingBetween(DocxUnits.MIN_LINE_HEIGHT, LineSpacingRule.EXACT);
        CTSectPr section;
        if (last) {
            section = DocxXmlHelper.bodySection(document);
        } else {
            var paragraphProperties = end.getCTP().isSetPPr()
                    ? end.getCTP().getPPr()
                    : end.getCTP().addNewPPr();
            section = paragraphProperties.addNewSectPr();
        }
        DocxPageLayoutWriter.applyPageLayout(section, page.geometry());
    }

    /** Одноколоночная страница: строки текста и таблицы в порядке сверху вниз. */
    private static void addSingleFlow(XWPFDocument document, PageContent page,
                                      List<TextBlock> blocks, DocxNumbering numbering,
                                      int imageTwips) {
        List<Row> rows = buildRows(blocks);
        List<FlowItem> items = new ArrayList<>();
        for (Row row : rows) {
            items.add(new FlowItem(row.top(), row, null));
        }
        for (TableGraph table : page.tables()) {
            if (table.bounds() != null) {
                items.add(new FlowItem(table.bounds().top(), null, table));
            }
        }
        items.sort(Comparator.comparingDouble(FlowItem::top));

        int cursor = imageTwips;
        boolean previousTable = false;
        for (FlowItem item : items) {
            try {
                int top = DocxUnits.toTwips(item.top());
                if (top > cursor) {
                    int gap = top - cursor;
                    if (gap >= 10) {
                        DocxTextRenderer.addSpacer(document, gap);
                    }
                    cursor = top;
                }
                if (item.table() != null) {
                    if (previousTable && top <= cursor) {
                        DocxTextRenderer.addThinParagraph(document);
                        cursor += DocxUnits.toTwips(DocxUnits.MIN_LINE_HEIGHT);
                    }
                    DocxTableRenderer.addTable(document, item.table(), numbering);
                    cursor = Math.max(cursor,
                            top + DocxTableRenderer.heightTwips(item.table()));
                    previousTable = true;
                } else {
                    Row row = item.row();
                    DocxTextRenderer.addFlowRow(document, row.pieces(), 0f,
                            page.geometry().widthPoints(), row.top(), row.heightTwips(),
                            numbering);
                    cursor = Math.max(cursor, top + row.heightTwips());
                    previousTable = false;
                }
            } catch (RuntimeException exception) {
                // Проблемный объект пропускаем, остальное размещаем дальше.
            }
        }
    }

    /**
     * Многоколоночная страница: каждый столбец PDF идёт в свою колонку
     * Word-секции, между колонками ставится явный column break.
     */
    private static void addColumnsFlow(XWPFDocument document, PageContent page,
                                       List<TextBlock> blocks, DocxNumbering numbering,
                                       int imageTwips) {
        PageColumns columns = page.columns();
        int count = columns.columns().size();
        List<List<TextBlock>> byColumn = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            byColumn.add(new ArrayList<>());
        }
        for (TextBlock block : blocks) {
            float center = (block.getLeft() + block.getRight()) / 2f;
            PageColumns.Column column = columns.at(center);
            int index = column == null ? 0 : Math.max(0, columns.columns().indexOf(column));
            byColumn.get(index).add(block);
        }
        for (int c = 0; c < count; c++) {
            PageColumns.Column column = columns.columns().get(c);
            List<Row> rows = buildRows(byColumn.get(c));
            int cursor = c == 0 ? imageTwips : 0;
            for (Row row : rows) {
                try {
                    int top = DocxUnits.toTwips(row.top());
                    if (top > cursor) {
                        int gap = top - cursor;
                        if (gap >= 10) {
                            DocxTextRenderer.addSpacer(document, gap);
                        }
                        cursor = top;
                    }
                    DocxTextRenderer.addFlowRow(document, row.pieces(), column.left(),
                            column.right(), row.top(), row.heightTwips(), numbering);
                    cursor = Math.max(cursor, top + row.heightTwips());
                } catch (RuntimeException exception) {
                    // Проблемную строку пропускаем
                }
            }
            if (c < count - 1) {
                DocxTextRenderer.addColumnBreak(document);
            }
        }
    }

    /**
     * Собирает визуальные строки страницы: фрагменты с близкой координатой Y
     * (в том числе из соседних блоков без рамок) попадают в один абзац с
     * табуляциями.
     */
    private static List<Row> buildRows(List<TextBlock> blocks) {
        List<Piece> pieces = new ArrayList<>();
        int blockIndex = 0;
        for (TextBlock block : blocks) {
            blockIndex++;
            for (TextLine line : block.getLines()) {
                List<TextSegment> segments = line.segments().isEmpty()
                        ? List.of(new TextSegment(line.text(), line.left(), line.top(),
                                line.right(), line.bottom(), TextAlignment.LEFT))
                        : line.segments();
                TextStyle style = line.style() == null ? TextStyle.DEFAULT : line.style();
                for (int i = 0; i < segments.size(); i++) {
                    pieces.add(new Piece(segments.get(i), style,
                            i == 0 ? line.numbering() : null, line.top(), blockIndex));
                }
            }
        }
        pieces.sort(Comparator.comparingDouble(Piece::top)
                .thenComparingDouble(piece -> piece.segment().left()));

        List<Row> rows = new ArrayList<>();
        List<Piece> current = null;
        float rowTop = 0f;
        float rowMin = 0f;
        for (Piece piece : pieces) {
            boolean sameRow = current != null
                    && piece.top() - rowMin <= ROW_TOLERANCE
                    && !conflicts(current, piece);
            if (!sameRow) {
                if (current != null) {
                    rows.add(rowOf(rowTop, current));
                }
                current = new ArrayList<>();
                rowTop = piece.top();
                rowMin = piece.top();
            } else {
                rowTop = Math.max(rowTop, piece.top());
                rowMin = Math.min(rowMin, piece.top());
            }
            current.add(piece);
        }
        if (current != null) {
            rows.add(rowOf(rowTop, current));
        }

        List<Row> withHeights = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            Row next = i + 1 < rows.size() ? rows.get(i + 1) : null;
            withHeights.add(new Row(row.top(), row.pieces(),
                    rowHeightTwips(row, next)));
        }
        return withHeights;
    }

    /**
     * Нельзя объединять в одну строку соседние строки одного блока или
     * пересекающиеся по X фрагменты (иначе табуляция уведёт текст в сторону).
     */
    private static boolean conflicts(List<Piece> row, Piece piece) {
        for (Piece other : row) {
            if (other.block() == piece.block()) {
                if (Math.abs(piece.top() - other.top()) > 0.5f) {
                    return true;
                }
                continue;
            }
            float overlap = Math.min(piece.segment().right(), other.segment().right())
                    - Math.max(piece.segment().left(), other.segment().left());
            if (overlap > 1f) {
                return true;
            }
        }
        return false;
    }

    private static Row rowOf(float top, List<Piece> pieces) {
        List<DocxTextRenderer.FlowPiece> rowPieces = new ArrayList<>(pieces.size());
        for (Piece piece : pieces) {
            rowPieces.add(new DocxTextRenderer.FlowPiece(piece.segment(), piece.style(),
                    piece.numbering(), piece.top()));
        }
        return new Row(top, rowPieces, 0);
    }

    /** Высота абзаца строки: шаг соседних строк PDF, если он разумный. */
    private static int rowHeightTwips(Row row, Row next) {
        float fontSize = DocxTextRenderer.maxFontSize(row.pieces());
        float natural = fontSize * 1.15f;
        float height = natural;
        if (next != null) {
            float pitch = next.top() - row.top();
            float min = fontSize * 0.9f;
            if (pitch > 0f && pitch <= natural * 1.35f) {
                height = Math.max(min, pitch);
            }
        }
        return Math.max(DocxUnits.toTwips(DocxUnits.MIN_LINE_HEIGHT),
                DocxUnits.toTwips(height));
    }

    private record Piece(TextSegment segment, TextStyle style, Numbering numbering, float top,
                         int block) {
    }

    private record Row(float top, List<DocxTextRenderer.FlowPiece> pieces, int heightTwips) {
    }

    private record FlowItem(float top, Row row, TableGraph table) {
    }

    /**
     * Колонтитулы страницы пишутся в её секцию: строки шапки и подвала уже
     * вырезаны из тела модели, поэтому в основном тексте не дублируются.
     */
    private static void addDecor(XWPFDocument document, CTSectPr section, PageDecor decor) {
        if (decor == null || decor.isEmpty()) {
            return;
        }
        XWPFHeaderFooterPolicy policy = new XWPFHeaderFooterPolicy(document, section);
        if (!decor.header().isEmpty()) {
            addDecorParagraphs(policy.createHeader(STHdrFtr.DEFAULT), decor.header());
        }
        if (!decor.footer().isEmpty()) {
            addDecorParagraphs(policy.createFooter(STHdrFtr.DEFAULT), decor.footer());
        }
    }

    private static void addDecorParagraphs(XWPFHeaderFooter part, List<TextBlock> blocks) {
        for (TextBlock block : blocks) {
            XWPFParagraph paragraph = part.createParagraph();
            paragraph.setSpacingBefore(0);
            paragraph.setSpacingAfter(0);
            for (TextLine line : block.getLines()) {
                for (TextSegment segment : line.segments()) {
                    for (var span : segment.spans().isEmpty()
                            ? List.of(new converter.domain.text.TextSpan(line.text(), line.style()))
                            : segment.spans()) {
                        XWPFRun run = paragraph.createRun();
                        DocxStyleMapper.applyStyle(run,
                                span.style() == null ? TextStyle.DEFAULT : span.style());
                        run.setText(span.text());
                    }
                }
            }
        }
    }
}
