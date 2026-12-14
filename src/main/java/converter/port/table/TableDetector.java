package converter.port.table;

import converter.domain.geometry.PageLines;
import converter.domain.table.TableGraph;

import java.util.List;

/** Находит таблицы на странице по её линиям. */
public interface TableDetector {

    List<TableGraph> detect(int pageIndex, PageLines lines);
}
