package converter.domain.page;

import converter.domain.geometry.PageGeometry;
import converter.domain.image.PageImage;
import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;
import converter.domain.text.TextLine;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Документ целиком: страницы с привязанным к ним содержимым и плоские списки
 * в исходном порядке. Группировка по страницам выполняется только здесь, чтобы
 * все экспортёры видели одинаковую раскладку.
 *
 * Строки колонтитулов отделяются от тела: в плоском списке блоков остаётся
 * только основной текст, а шапка и подвал страницы уходят в {@link PageDecor}.
 */
public record DocumentContent(Path source,
                              List<PageContent> pages,
                              List<TableGraph> tables,
                              List<TextBlock> textBlocks,
                              List<PageImage> images) {

    public DocumentContent {
        pages = List.copyOf(pages);
        tables = List.copyOf(tables);
        textBlocks = List.copyOf(textBlocks);
        images = List.copyOf(images);
    }

    /**
     * Собирает модель документа из плоских списков. Правила группировки:
     * таблица с индексом -1 попадает на первую страницу, блоки и картинки —
     * строго на свою; отсутствующая геометрия заменяется A4; плоские списки
     * сохраняют исходный порядок. Строки колонтитулов выносятся из блоков
     * в шапку/подвал страницы.
     */
    public static DocumentContent fromFlat(Path source, List<PageGeometry> layouts,
                                           List<TableGraph> tables, List<TextBlock> textBlocks,
                                           List<PageImage> images) {
        List<TextBlock> body = new ArrayList<>();
        Map<Integer, List<TextBlock>> headers = new HashMap<>();
        Map<Integer, List<TextBlock>> footers = new HashMap<>();
        for (TextBlock block : textBlocks) {
            splitDecor(block, body, headers, footers);
        }

        int contentPages = 0;
        for (TableGraph table : tables) {
            contentPages = Math.max(contentPages, table.getPageIndex() + 1);
        }
        for (TextBlock block : body) {
            contentPages = Math.max(contentPages, block.getPageIndex() + 1);
        }
        for (PageImage image : images) {
            contentPages = Math.max(contentPages, image.pageIndex() + 1);
        }
        if (!tables.isEmpty() || !body.isEmpty() || !images.isEmpty()) {
            contentPages = Math.max(contentPages, 1);
        }

        int pageCount = Math.max(layouts.size(), contentPages);
        List<PageContent> pages = new ArrayList<>();
        for (int page = 0; page < pageCount; page++) {
            PageGeometry geometry = page < layouts.size() ? layouts.get(page) : PageGeometry.A4;
            List<TextBlock> pageBlocks = blocksOnPage(body, page);
            List<TableGraph> pageTables = tablesOnPage(tables, page);
            pages.add(new PageContent(page, geometry,
                    pageTables,
                    pageBlocks,
                    imagesOnPage(images, page),
                    new PageDecor(headers.getOrDefault(page, List.of()),
                            footers.getOrDefault(page, List.of())),
                    PageColumns.of(pageBlocks, pageTables, geometry.widthPoints())));
        }
        return new DocumentContent(source, pages, tables, body, images);
    }

    /** Делит блок на тело и строки колонтитулов; тело остаётся блоком с новым габаритом. */
    private static void splitDecor(TextBlock block, List<TextBlock> body,
                                   Map<Integer, List<TextBlock>> headers,
                                   Map<Integer, List<TextBlock>> footers) {
        List<TextLine> lines = block.getLines();
        List<TextLine> bodyLines = new ArrayList<>();
        for (TextLine line : lines) {
            if (PageDecor.isHeader(line.text())) {
                headers.computeIfAbsent(block.getPageIndex(), key -> new ArrayList<>())
                        .add(part(block, List.of(line)));
            } else if (PageDecor.isFooter(line.text())) {
                footers.computeIfAbsent(block.getPageIndex(), key -> new ArrayList<>())
                        .add(part(block, List.of(line)));
            } else {
                bodyLines.add(line);
            }
        }
        if (bodyLines.isEmpty()) {
            return;
        }
        body.add(bodyLines.size() == lines.size() ? block : part(block, bodyLines));
    }

    /** Блок из части строк с пересчитанным габаритом. */
    private static TextBlock part(TextBlock block, List<TextLine> lines) {
        float left = Float.MAX_VALUE;
        float top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        for (TextLine line : lines) {
            left = Math.min(left, line.left());
            top = Math.min(top, line.top());
            right = Math.max(right, line.right());
            bottom = Math.max(bottom, line.bottom());
        }
        return new TextBlock(block.getPageIndex(), left, top, right, bottom,
                block.getTextOrientation(), lines, block.getStyle());
    }

    private static List<TableGraph> tablesOnPage(List<TableGraph> tables, int page) {
        List<TableGraph> result = new ArrayList<>();
        for (TableGraph table : tables) {
            // Таблица без известной страницы попадает на первую.
            if (Math.max(table.getPageIndex(), 0) == page) {
                result.add(table);
            }
        }
        return result;
    }

    private static List<TextBlock> blocksOnPage(List<TextBlock> blocks, int page) {
        List<TextBlock> result = new ArrayList<>();
        for (TextBlock block : blocks) {
            if (block.getPageIndex() == page) {
                result.add(block);
            }
        }
        return result;
    }

    private static List<PageImage> imagesOnPage(List<PageImage> images, int page) {
        List<PageImage> result = new ArrayList<>();
        for (PageImage image : images) {
            if (image.pageIndex() == page) {
                result.add(image);
            }
        }
        return result;
    }
}
