package converter.port.input;

import java.io.IOException;

/** Открытый PDF-документ; страницы доступны, пока reader не закрыт. */
public interface PdfDocumentReader extends AutoCloseable {

    int pageCount();

    PageContentExtractor page(int index);

    @Override
    void close() throws IOException;
}
