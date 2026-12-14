package converter.port.text;

import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;
import converter.domain.text.TextFragment;

import java.util.List;

/** Собирает текст вне таблиц в блоки-абзацы. */
public interface TextBlockBuilder {

    List<TextBlock> build(int pageIndex, List<TextFragment> fragments,
                          List<TableGraph> tablesOnPage);
}
