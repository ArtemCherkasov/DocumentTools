package converter.port.table;

import converter.domain.table.TableGraph;
import converter.domain.text.TextFragment;

import java.util.List;

/** Проставляет текст страницы в ячейки таблицы. */
public interface TextBinder {

    void bind(TableGraph table, List<TextFragment> fragments);
}
