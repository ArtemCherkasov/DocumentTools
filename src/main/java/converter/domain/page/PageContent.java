package converter.domain.page;

import converter.domain.geometry.PageGeometry;
import converter.domain.image.PageImage;
import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;

import java.util.List;

/** Содержимое одной страницы: геометрия, таблицы, текст, картинки, колонтитулы и колонки. */
public record PageContent(int index, PageGeometry geometry,
                          List<TableGraph> tables, List<TextBlock> textBlocks,
                          List<PageImage> images, PageDecor decor, PageColumns columns) {

    public PageContent {
        tables = List.copyOf(tables);
        textBlocks = List.copyOf(textBlocks);
        images = List.copyOf(images);
        decor = decor == null ? PageDecor.EMPTY : decor;
        columns = columns == null ? PageColumns.EMPTY : columns;
    }

    public PageContent(int index, PageGeometry geometry, List<TableGraph> tables,
                       List<TextBlock> textBlocks, List<PageImage> images, PageDecor decor) {
        this(index, geometry, tables, textBlocks, images, decor, PageColumns.EMPTY);
    }

    public PageContent(int index, PageGeometry geometry, List<TableGraph> tables,
                       List<TextBlock> textBlocks, List<PageImage> images) {
        this(index, geometry, tables, textBlocks, images, PageDecor.EMPTY, PageColumns.EMPTY);
    }
}
