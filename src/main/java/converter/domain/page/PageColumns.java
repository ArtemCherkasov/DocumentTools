package converter.domain.page;

import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;

import java.util.ArrayList;
import java.util.List;

/**
 * Колонки страницы по горизонтали: интервалы текста, разделённые пустыми
 * вертикальными коридорами. Используются для многоколоночных секций DOCX,
 * чтобы поток абзацев раскладывался по тем же колонкам, что и в PDF.
 */
public record PageColumns(List<Column> columns) {

    /** Колонка: интервал по X в пунктах. */
    public record Column(float left, float right) {
        public float width() {
            return right - left;
        }
    }

    public static final PageColumns EMPTY = new PageColumns(List.of());

    /** Минимальная ширина коридора между колонками и самой колонки, в пунктах. */
    private static final float MIN_GUTTER = 6f;
    private static final float MIN_COLUMN = 20f;
    /** Шаг растра при поиске коридоров, в пунктах: точнее округления до целого. */
    private static final float STEP = 0.5f;

    public PageColumns {
        columns = List.copyOf(columns);
    }

    public boolean multi() {
        return columns.size() > 1;
    }

    /** Колонка, в которую попадает точка X; иначе ближайшая (или {@code null}). */
    public Column at(float x) {
        if (columns.isEmpty()) {
            return null;
        }
        Column best = columns.get(0);
        float bestDistance = Float.MAX_VALUE;
        for (Column column : columns) {
            float distance = x < column.left() ? column.left() - x
                    : x > column.right() ? x - column.right() : 0f;
            if (distance < bestDistance) {
                best = column;
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * Колонки по габаритам блоков и таблиц страницы: коридор — полоса X,
     * которую не пересекает ни текст, ни таблица. Таблица на всю ширину
     * закрывает коридор, иначе она не поместится в колонку Word.
     */
    public static PageColumns of(List<TextBlock> blocks, float pageWidth) {
        return of(blocks, List.of(), pageWidth);
    }

    public static PageColumns of(List<TextBlock> blocks, List<TableGraph> tables, float pageWidth) {
        List<TextBlock> horizontal = new ArrayList<>();
        for (TextBlock block : blocks) {
            if (block.getTextOrientation() == 0) {
                horizontal.add(block);
            }
        }
        if (horizontal.size() < 2 || pageWidth <= 0f) {
            return EMPTY;
        }
        // Таблицы надёжно верстаются только в одноколоночной секции.
        if (tables != null && !tables.isEmpty()) {
            return EMPTY;
        }
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (TextBlock block : horizontal) {
            min = Math.min(min, block.getLeft());
            max = Math.max(max, block.getRight());
        }
        List<float[]> tableRanges = new ArrayList<>();
        for (TableGraph table : tables) {
            if (table.bounds() == null) {
                continue;
            }
            tableRanges.add(new float[]{table.bounds().left(), table.bounds().right()});
            min = Math.min(min, table.bounds().left());
            max = Math.max(max, table.bounds().right());
        }
        if (max - min < MIN_COLUMN * 2f) {
            return EMPTY;
        }
        int size = (int) Math.ceil((max - min) / STEP) + 1;
        boolean[] covered = new boolean[size];
        for (TextBlock block : horizontal) {
            int from = Math.max(0, (int) Math.floor((block.getLeft() - min) / STEP));
            int to = Math.min(size, (int) Math.ceil((block.getRight() - min) / STEP));
            for (int i = from; i < to; i++) {
                covered[i] = true;
            }
        }
        for (float[] range : tableRanges) {
            int from = Math.max(0, (int) Math.floor((range[0] - min) / STEP));
            int to = Math.min(size, (int) Math.ceil((range[1] - min) / STEP));
            for (int i = from; i < to; i++) {
                covered[i] = true;
            }
        }

        int minGutterSteps = Math.round(MIN_GUTTER / STEP);
        List<Column> columns = new ArrayList<>();
        float start = min;
        int runStart = -1;
        for (int i = 0; i < size; i++) {
            if (!covered[i] && runStart < 0) {
                runStart = i;
            } else if (covered[i] && runStart >= 0) {
                // Коридоры у краёв контента — это поля, а не границы колонок.
                if (runStart > 0 && i - runStart >= minGutterSteps) {
                    float gutterStart = min + runStart * STEP;
                    if (gutterStart - start >= MIN_COLUMN) {
                        columns.add(new Column(start, gutterStart));
                    }
                    start = min + i * STEP;
                }
                runStart = -1;
            }
        }
        if (max - start >= MIN_COLUMN) {
            columns.add(new Column(start, max));
        }
        return columns.size() > 1 ? new PageColumns(columns) : EMPTY;
    }
}
