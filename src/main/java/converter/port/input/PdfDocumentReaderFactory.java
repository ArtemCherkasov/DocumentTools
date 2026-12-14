package converter.port.input;

import java.io.IOException;
import java.nio.file.Path;

/** Открывает PDF-документ для чтения содержимого. */
public interface PdfDocumentReaderFactory {

    PdfDocumentReader open(Path pdf) throws IOException;
}
