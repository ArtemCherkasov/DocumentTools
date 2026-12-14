package converter.application;

import converter.port.export.DocumentExporter;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Параметры одного запуска конвертации: вход, каталог вывода и набор экспортёров. */
public record ConversionConfig(Path input, Path outputDir, List<DocumentExporter> exporters) {

    public ConversionConfig {
        input = Objects.requireNonNull(input, "input");
        outputDir = Objects.requireNonNull(outputDir, "outputDir");
        exporters = List.copyOf(exporters);
    }
}
