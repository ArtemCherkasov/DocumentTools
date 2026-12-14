package converter.adapters.docx;

import converter.domain.geometry.Box;
import converter.domain.page.PageContent;
import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Порядок размещения объектов на странице. Текстовые блоки пишутся в порядке
 * чтения, который определил построитель блоков (колонки — целиком), таблицы
 * вставляются между ними по своим координатам.
 */
final class DocxPageComposer {

    private DocxPageComposer() {
    }

    static List<DocxPageItem> items(PageContent page) {
        List<DocxPageItem> tables = new ArrayList<>();
        for (TableGraph table : page.tables()) {
            Box bounds = table.bounds();
            float[] box = bounds == null
                    ? new float[]{0, 0, 0, 0}
                    : new float[]{bounds.left(), bounds.top(), bounds.right(), bounds.bottom()};
            tables.add(new DocxPageItem(box, table, null));
        }
        tables.sort(Comparator.comparingDouble((DocxPageItem item) -> item.box()[1])
                .thenComparingDouble(item -> item.box()[0]));

        List<DocxPageItem> items = new ArrayList<>();
        int next = 0;
        for (TextBlock block : page.textBlocks()) {
            while (next < tables.size() && tables.get(next).box()[1] <= block.getTop()) {
                items.add(tables.get(next));
                next++;
            }
            items.add(new DocxPageItem(new float[]{block.getLeft(), block.getTop(),
                    block.getRight(), block.getBottom()}, null, block));
        }
        while (next < tables.size()) {
            items.add(tables.get(next));
            next++;
        }
        return items;
    }
}
