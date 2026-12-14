package converter.application;

import converter.domain.image.PageImage;
import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Результат конвертации: входной PDF, созданный DOCX, список SVG, найденные
 * таблицы, блоки текста вне таблиц, изображения и файлы всех экспортёров.
 */
public record ConversionResult(Path pdf, Path docx, List<Path> svgFiles,
                               List<TableGraph> tables, List<TextBlock> textBlocks,
                               List<PageImage> images,
                               Map<String, List<Path>> outputs) {

    public ConversionResult {
        svgFiles = List.copyOf(svgFiles);
        tables = List.copyOf(tables);
        textBlocks = List.copyOf(textBlocks);
        images = List.copyOf(images);
        outputs = Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
    }

    public int tableCount() {
        return tables.size();
    }
}
