package converter.adapters.docx;

import converter.domain.geometry.Box;
import converter.domain.table.BorderSide;
import converter.domain.table.CellBorders;
import converter.domain.table.Edge;
import converter.domain.table.TableCell;
import converter.domain.table.TableGraph;
import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBorder;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTHeight;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblBorders;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblCellMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblGrid;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblLayoutType;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblWidth;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTc;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTVMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STHeightRule;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblLayoutType;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Плавающая таблица DOCX по графу ячеек исходного PDF. */
final class DocxTableRenderer {

    private DocxTableRenderer() {
    }

    /** Добавляет таблицу на свою страницу в координатах PDF. */
    static void addTable(XWPFDocument document, TableGraph graph, DocxNumbering numbering) {
        List<TableCell> blocks = graph.getMergeRectangles();
        if (blocks.isEmpty()) {
            return;
        }

        int blockRows = 0;
        int blockCols = 0;
        for (TableCell block : blocks) {
            blockRows = Math.max(blockRows, block.getRow() + block.getYMerge() + 1);
            blockCols = Math.max(blockCols, block.getCol() + block.getXMerge() + 1);
        }

        List<Float> xs = gridCoords(graph, true);
        List<Float> ys = gridCoords(graph, false);
        // Таблица покрывает всю сетку: колонки/строки, где в исходнике нет полных
        // ячеек, всё равно должны попасть в DOCX — иначе пропадают рамки.
        int rows = Math.max(1, Math.max(blockRows, ys.size() - 1));
        int cols = Math.max(1, Math.max(blockCols, xs.size() - 1));

        int[] columnWidths = columnWidths(xs, cols, DocxUnits.TABLE_WIDTH_TWIPS);
        XWPFTable table = document.createTable(rows, cols);
        applyTableLayout(table, graph, rows, xs, ys, columnWidths);
        applyCellWidths(table, blocks, columnWidths, rows, cols);

        // Пустые абзацы надо проставить до удаления ячеек: после removeTc списки POI устаревают.
        // Минимальная высота абзаца не даёт пустой ячейке задавать высоту строки.
        for (XWPFTableRow row : table.getRows()) {
            for (XWPFTableCell cell : row.getTableCells()) {
                CTTcPr cellProperties = cell.getCTTc().isSetTcPr()
                        ? cell.getCTTc().getTcPr()
                        : cell.getCTTc().addNewTcPr();
                // Строки уже разбиты как в PDF: Word не должен переносить их заново.
                if (!cellProperties.isSetNoWrap()) {
                    cellProperties.addNewNoWrap();
                }
                XWPFParagraph paragraph = cell.getParagraphs().isEmpty()
                        ? cell.addParagraph()
                        : cell.getParagraphs().get(0);
                paragraph.setSpacingBefore(0);
                paragraph.setSpacingAfter(0);
                paragraph.setSpacingBetween(DocxUnits.MIN_LINE_HEIGHT, LineSpacingRule.EXACT);
            }
        }

        boolean[][] covered = new boolean[rows][cols];
        boolean[][] inBlock = new boolean[rows][cols];
        for (TableCell block : blocks) {
            int span = block.getXMerge() + 1;
            int blockHeight = block.getYMerge() + 1;
            for (int r = block.getRow(); r < block.getRow() + blockHeight; r++) {
                for (int c = block.getCol(); c < block.getCol() + span; c++) {
                    inBlock[r][c] = true;
                    if (c != block.getCol()) {
                        covered[r][c] = true;
                    }
                }
            }
            mergeCells(table, block, span, blockHeight);
        }

        // Участки вне шаблона (там, где в PDF нет полных ячеек) оставляем
        // отдельными колонками: иначе Word при разных объединениях в соседних
        // строках дорисовывает линию там, где в PDF её нет.
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (inBlock[r][c]) {
                    continue;
                }
                CellBorders borders = CellBorders.NONE;
                if (xs.size() == cols + 1 && ys.size() == rows + 1) {
                    borders = graph.bordersFor(xs.get(c), ys.get(r),
                            xs.get(c + 1), ys.get(r + 1));
                }
                DocxStyleMapper.applyBorders(table.getRow(r).getCell(c), borders);
            }
        }

        // Текст и выравнивание — до удаления ячеек, пока индексы колонок исходные.
        for (TableCell block : blocks) {
            DocxTextRenderer.fillCell(table.getRow(block.getRow()).getCell(block.getCol()),
                    block, numbering);
            // Рамки ставим на каждую строку блока: у вертикально объединённых
            // ячеек CONTINUE-строки иначе остаются без боковых границ.
            applyBlockBorders(table, block);
        }

        for (int r = rows - 1; r >= 0; r--) {
            CTRow row = table.getRow(r).getCtRow();
            for (int c = cols - 1; c >= 0; c--) {
                if (covered[r][c]) {
                    row.removeTc(c);
                }
            }
        }
    }

    /** Рамки блока: внешние стороны на своих местах, внутренние — невидимые. */
    private static void applyBlockBorders(XWPFTable table, TableCell block) {
        int height = block.getYMerge() + 1;
        CellBorders borders = block.getBorders();
        for (int i = 0; i < height; i++) {
            XWPFTableCell cell = table.getRow(block.getRow() + i).getCell(block.getCol());
            CellBorders rowBorders = new CellBorders(
                    i == 0 ? borders.top() : BorderSide.NONE,
                    borders.right(),
                    i == height - 1 ? borders.bottom() : BorderSide.NONE,
                    borders.left());
            DocxStyleMapper.applyBorders(cell, rowBorders);
        }
    }

    /** Проставляет gridSpan / vMerge для одного блока ячеек. */
    private static void mergeCells(XWPFTable table, TableCell block, int span, int height) {
        if (span == 1 && height == 1) {
            return;
        }
        for (int i = 0; i < height; i++) {
            XWPFTableCell cell = table.getRow(block.getRow() + i).getCell(block.getCol());
            CTTc tc = cell.getCTTc();
            CTTcPr properties = tc.isSetTcPr() ? tc.getTcPr() : tc.addNewTcPr();
            if (span > 1) {
                setGridSpan(cell, span);
            }
            if (height > 1) {
                CTVMerge merge = properties.isSetVMerge() ? properties.getVMerge() : properties.addNewVMerge();
                merge.setVal(i == 0 ? STMerge.RESTART : STMerge.CONTINUE);
            }
        }
    }

    private static void setGridSpan(XWPFTableCell cell, int span) {
        CTTc tc = cell.getCTTc();
        CTTcPr properties = tc.isSetTcPr() ? tc.getTcPr() : tc.addNewTcPr();
        CTDecimalNumber gridSpan = properties.isSetGridSpan()
                ? properties.getGridSpan()
                : properties.addNewGridSpan();
        gridSpan.setVal(BigInteger.valueOf(span));
    }

    /** Размеры таблицы и её абсолютное положение по координатам PDF. */
    private static void applyTableLayout(XWPFTable table, TableGraph graph, int rows,
                                         List<Float> xs, List<Float> ys, int[] columnWidths) {
        CTTblPr properties = table.getCTTbl().getTblPr();

        Box bounds = graph.bounds();

        int tableWidth = 0;
        for (int columnWidth : columnWidths) {
            tableWidth += columnWidth;
        }

        CTTblWidth width = properties.isSetTblW() ? properties.getTblW() : properties.addNewTblW();
        width.setType(STTblWidth.DXA);
        width.setW(BigInteger.valueOf(Math.max(1, tableWidth)));

        // Поток: таблица сдвинута влево на своё место из PDF.
        CTTblWidth indent = properties.isSetTblInd()
                ? properties.getTblInd()
                : properties.addNewTblInd();
        indent.setType(STTblWidth.DXA);
        indent.setW(BigInteger.valueOf(Math.max(0,
                DocxUnits.toTwips(bounds == null ? 0f : bounds.left()))));

        CTTblGrid grid = table.getCTTbl().getTblGrid();
        if (grid == null) {
            grid = table.getCTTbl().addNewTblGrid();
        }
        while (grid.sizeOfGridColArray() > 0) {
            grid.removeGridCol(0);
        }
        for (int columnWidth : columnWidths) {
            grid.addNewGridCol().setW(BigInteger.valueOf(columnWidth));
        }

        applyRowHeights(table, ys, rows);

        if (properties.isSetTblBorders()) {
            properties.unsetTblBorders();
        }
        // На уровне таблицы границ нет: все линии задаются ячейками, поэтому
        // там, где в PDF линий не было, в DOCX они тоже не появятся.
        CTTblBorders borders = properties.addNewTblBorders();
        DocxStyleMapper.setNilBorder(borders.addNewTop());
        DocxStyleMapper.setNilBorder(borders.addNewLeft());
        DocxStyleMapper.setNilBorder(borders.addNewBottom());
        DocxStyleMapper.setNilBorder(borders.addNewRight());
        DocxStyleMapper.setNilBorder(borders.addNewInsideH());
        DocxStyleMapper.setNilBorder(borders.addNewInsideV());

        // Фиксированный layout обязателен: иначе Word пересчитывает ширины колонок
        // по содержимому и сетка перестаёт совпадать с PDF.
        CTTblLayoutType layout = properties.isSetTblLayout()
                ? properties.getTblLayout()
                : properties.addNewTblLayout();
        layout.setType(STTblLayoutType.FIXED);

        // Нулевые поля ячеек: отступ текста задаётся абзацем. Поля ячейки
        // уменьшают полезную ширину узких колонок, и Word расширяет их,
        // сдвигая всю сетку относительно PDF.
        CTTblCellMar margins = properties.isSetTblCellMar()
                ? properties.getTblCellMar()
                : properties.addNewTblCellMar();
        setTableMargin(margins.isSetTop() ? margins.getTop() : margins.addNewTop(), 0);
        setTableMargin(margins.isSetLeft() ? margins.getLeft() : margins.addNewLeft(), 0);
        setTableMargin(margins.isSetBottom() ? margins.getBottom() : margins.addNewBottom(), 0);
        setTableMargin(margins.isSetRight() ? margins.getRight() : margins.addNewRight(), 0);
    }

    private static void setTableMargin(CTTblWidth margin, int twips) {
        margin.setType(STTblWidth.DXA);
        margin.setW(BigInteger.valueOf(twips));
    }

    /**
     * Ширина каждой ячейки в twips: для объединённого блока — сумма его колонок,
     * для остальных — ширина одной колонки сетки. Сумма ширин в строке равна tblW.
     */
    private static void applyCellWidths(XWPFTable table, List<TableCell> blocks,
                                        int[] columnWidths, int rows, int cols) {
        int[][] widths = new int[rows][cols];
        for (int r = 0; r < rows; r++) {
            System.arraycopy(columnWidths, 0, widths[r], 0, cols);
        }
        for (TableCell block : blocks) {
            int firstCol = Math.max(0, block.getCol());
            int lastCol = Math.min(cols, block.getCol() + block.getXMerge() + 1);
            int firstRow = Math.max(0, block.getRow());
            int lastRow = Math.min(rows, block.getRow() + block.getYMerge() + 1);
            if (firstCol >= lastCol) {
                continue;
            }
            int spanWidth = 0;
            for (int c = firstCol; c < lastCol; c++) {
                spanWidth += columnWidths[c];
            }
            for (int r = firstRow; r < lastRow; r++) {
                for (int c = firstCol; c < lastCol; c++) {
                    widths[r][c] = spanWidth;
                }
            }
        }
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                setCellWidth(table.getRow(r).getCell(c), widths[r][c]);
            }
        }
    }

    private static void setCellWidth(XWPFTableCell cell, int twips) {
        CTTc tc = cell.getCTTc();
        CTTcPr properties = tc.isSetTcPr() ? tc.getTcPr() : tc.addNewTcPr();
        CTTblWidth width = properties.isSetTcW() ? properties.getTcW() : properties.addNewTcW();
        width.setType(STTblWidth.DXA);
        width.setW(BigInteger.valueOf(Math.max(1, twips)));
    }

    private static int[] columnWidths(List<Float> xs, int cols, int tableWidth) {
        int[] widths = new int[cols];
        if (xs.size() == cols + 1) {
            for (int i = 0; i < cols; i++) {
                widths[i] = Math.max(1, DocxUnits.toTwips(xs.get(i + 1) - xs.get(i)));
            }
            return widths;
        }
        int even = Math.max(1, tableWidth / cols);
        for (int i = 0; i < cols; i++) {
            widths[i] = even;
        }
        return widths;
    }

    /** Высоты строк ровно по PDF-сетке: рост строки сдвинул бы всю страницу. */
    private static void applyRowHeights(XWPFTable table, List<Float> ys, int rows) {
        if (ys.size() != rows + 1) {
            return;
        }
        for (int r = 0; r < rows; r++) {
            float points = Math.max(DocxUnits.MIN_LINE_HEIGHT, ys.get(r + 1) - ys.get(r));
            CTRow row = table.getRow(r).getCtRow();
            var properties = row.isSetTrPr() ? row.getTrPr() : row.addNewTrPr();
            CTHeight trHeight = properties.sizeOfTrHeightArray() > 0
                    ? properties.getTrHeightArray(0)
                    : properties.addNewTrHeight();
            trHeight.setHRule(STHeightRule.EXACT);
            trHeight.setVal(BigInteger.valueOf(DocxUnits.toTwips(points)));
            if (properties.sizeOfCantSplitArray() == 0) {
                properties.addNewCantSplit();
            }
        }
    }

    /** Высота таблицы в twips по той же сетке, что и высоты строк. */
    static int heightTwips(TableGraph graph) {
        List<Float> ys = gridCoords(graph, false);
        if (ys.size() < 2) {
            return 0;
        }
        int total = 0;
        for (int r = 0; r + 1 < ys.size(); r++) {
            float points = Math.max(DocxUnits.MIN_LINE_HEIGHT, ys.get(r + 1) - ys.get(r));
            total += DocxUnits.toTwips(points);
        }
        return total;
    }

    /** Координаты сетки таблицы по её полным рёбрам (fallback — по ячейкам). */
    private static List<Float> gridCoords(TableGraph graph, boolean xAxis) {
        List<Float> values = new ArrayList<>();
        for (Edge edge : graph.getFullEdges()) {
            values.add(xAxis ? edge.getX1() : edge.getY1());
            values.add(xAxis ? edge.getX2() : edge.getY2());
        }
        if (values.isEmpty()) {
            for (TableCell block : graph.getMergeRectangles()) {
                for (float[] point : block.getPoints()) {
                    values.add(xAxis ? point[0] : point[1]);
                }
            }
        }
        values.sort(Float::compare);
        List<Float> unique = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (float value : values) {
            // то же квантование, что и в GridLines, — индексы колонок должны совпадать
            if (seen.add((long) Math.round(value * 10.0f))) {
                unique.add(value);
            }
        }
        return unique;
    }
}
