package converter.application;

import converter.domain.geometry.PageGeometry;
import converter.domain.geometry.PageLines;
import converter.domain.image.PageImage;
import converter.domain.page.DocumentContent;
import converter.domain.table.CoordinateAligner;
import converter.domain.table.TableGraph;
import converter.domain.text.TextBlock;
import converter.domain.text.TextFragment;
import converter.port.export.DocumentExporter;
import converter.port.input.PageContentExtractor;
import converter.port.input.PdfDocumentReader;
import converter.port.input.PdfDocumentReaderFactory;
import converter.port.table.TableDetector;
import converter.port.table.TextBinder;
import converter.port.text.TextBlockBuilder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Сценарий конвертации: чтение страниц → поиск таблиц → выравнивание координат →
 * постобработка графов → заполнение ячеек текстом → текст вне таблиц →
 * модель документа → выгрузка всеми настроенными экспортёрами.
 */
public final class ConversionPipeline {

    private static final List<TextFragment> NO_TEXT = List.of();

    private final PdfDocumentReaderFactory readerFactory;
    private final TableDetector tableDetector;
    private final TextBinder textBinder;
    private final TextBlockBuilder textBlockBuilder;

    public ConversionPipeline(PdfDocumentReaderFactory readerFactory,
                              TableDetector tableDetector,
                              TextBinder textBinder,
                              TextBlockBuilder textBlockBuilder) {
        this.readerFactory = readerFactory;
        this.tableDetector = tableDetector;
        this.textBinder = textBinder;
        this.textBlockBuilder = textBlockBuilder;
    }

    public ConversionResult convert(ConversionConfig config) throws IOException {
        DocumentContent document;
        try (PdfDocumentReader reader = readerFactory.open(config.input())) {
            document = read(config.input(), reader);
        }

        Map<String, List<Path>> outputs = new LinkedHashMap<>();
        for (DocumentExporter exporter : config.exporters()) {
            List<Path> files = exporter.export(document, config.outputDir());
            outputs.computeIfAbsent(exporter.id(), key -> new ArrayList<>()).addAll(files);
        }

        return new ConversionResult(config.input(), first(outputs, "docx"),
                outputs.getOrDefault("svg", List.of()), document.tables(),
                document.textBlocks(), document.images(), outputs);
    }

    /**
     * Читает и разбирает уже открытый документ. Читатель не закрывается —
     * его жизненным циклом управляет вызывающий код.
     */
    public DocumentContent read(Path source, PdfDocumentReader reader) throws IOException {
        List<TableGraph> tables = new ArrayList<>();
        List<TextBlock> textBlocks = new ArrayList<>();
        List<PageImage> images = new ArrayList<>();
        List<PageGeometry> geometries = new ArrayList<>();
        Map<Integer, List<TextFragment>> textByPage = new HashMap<>();

        int pageCount = reader.pageCount();
        for (int page = 0; page < pageCount; page++) {
            PageContentExtractor extractor = reader.page(page);
            geometries.add(extractor.geometry());

            PageLines lines = readLines(extractor);
            textByPage.put(page, readText(extractor));
            try {
                images.addAll(extractor.images());
            } catch (IOException | RuntimeException exception) {
                // Проблемная страница не должна ронять весь документ.
            }
            if (lines != null) {
                try {
                    tables.addAll(tableDetector.detect(page, lines));
                } catch (RuntimeException exception) {
                    // Повреждённая страница не должна прерывать конвертацию.
                }
            }
        }

        try {
            CoordinateAligner.align(tables);
        } catch (RuntimeException exception) {
            // выравнивание не критично
        }
        for (TableGraph table : tables) {
            try {
                table.prepare();
            } catch (RuntimeException exception) {
                // повреждённая таблица пропускается при выгрузке
            }
        }
        for (TableGraph table : tables) {
            try {
                textBinder.bind(table, textByPage.getOrDefault(table.getPageIndex(), NO_TEXT));
            } catch (RuntimeException exception) {
                // повреждённый текст страницы не должен прерывать конвертацию
            }
        }
        for (int page = 0; page < geometries.size(); page++) {
            try {
                textBlocks.addAll(textBlockBuilder.build(page,
                        textByPage.getOrDefault(page, NO_TEXT), tablesOnPage(tables, page)));
            } catch (RuntimeException exception) {
                // Проблемная страница не должна ронять весь документ.
            }
        }

        return DocumentContent.fromFlat(source, geometries, tables, textBlocks, images);
    }

    /** Линии страницы или {@code null}, если страница повреждена и таблицы искать не нужно. */
    private static PageLines readLines(PageContentExtractor extractor) {
        try {
            return extractor.lines();
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    private static List<TextFragment> readText(PageContentExtractor extractor) {
        try {
            return extractor.text();
        } catch (IOException | RuntimeException exception) {
            return NO_TEXT;
        }
    }

    private static Path first(Map<String, List<Path>> outputs, String id) {
        List<Path> files = outputs.get(id);
        return files == null || files.isEmpty() ? null : files.get(0);
    }

    private static List<TableGraph> tablesOnPage(List<TableGraph> tables, int page) {
        List<TableGraph> result = new ArrayList<>();
        for (TableGraph table : tables) {
            if (table.getPageIndex() == page) {
                result.add(table);
            }
        }
        return result;
    }
}
