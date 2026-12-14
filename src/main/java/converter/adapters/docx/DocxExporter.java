package converter.adapters.docx;

import converter.domain.page.DocumentContent;
import converter.port.export.DocumentExporter;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Экспорт модели документа в DOCX. */
public final class DocxExporter implements DocumentExporter {

    private final DocxDocumentWriter writer = new DocxDocumentWriter();

    @Override
    public String id() {
        return "docx";
    }

    @Override
    public List<Path> export(DocumentContent document, Path outputDir) throws IOException {
        Path target = outputDir.resolve(changeExtension(
                document.source().getFileName().toString(), ".docx"));
        try (OutputStream out = Files.newOutputStream(target)) {
            write(out, document);
        }
        return List.of(target);
    }

    /** Записать документ в поток (используется тестами и CLI). */
    public void write(OutputStream out, DocumentContent document) throws IOException {
        writer.write(out, document);
    }

    private static String changeExtension(String fileName, String extension) {
        int dot = fileName.lastIndexOf('.');
        return (dot < 0 ? fileName : fileName.substring(0, dot)) + extension;
    }
}
