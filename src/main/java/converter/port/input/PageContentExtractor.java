package converter.port.input;

import converter.domain.geometry.PageGeometry;
import converter.domain.geometry.PageLines;
import converter.domain.image.PageImage;
import converter.domain.text.TextFragment;

import java.io.IOException;
import java.util.List;

/** Доступ к содержимому одной страницы PDF. */
public interface PageContentExtractor {

    PageGeometry geometry();

    PageLines lines() throws IOException;

    List<TextFragment> text() throws IOException;

    List<PageImage> images() throws IOException;
}
