package converter.port.export;

import converter.domain.page.DocumentContent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Экспорт документа в один или несколько файлов. */
public interface DocumentExporter {

    /** Идентификатор формата: "docx", "xml", "svg". */
    String id();

    /** Выгружает документ в каталог и возвращает созданные файлы. */
    List<Path> export(DocumentContent document, Path outputDir) throws IOException;
}
