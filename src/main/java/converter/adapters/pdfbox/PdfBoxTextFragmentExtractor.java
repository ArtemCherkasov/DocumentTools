package converter.adapters.pdfbox;

import converter.domain.text.TextFragment;
import converter.domain.text.TextStyle;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Извлекает фрагменты текста страницы вместе с их габаритами и поворотом.
 * Координаты переводятся в систему страницы с осью Y вниз — ту же, что у линий
 * таблиц (см. {@link PdfBoxLineSegmentExtractor}).
 */
public final class PdfBoxTextFragmentExtractor {

    private final PDDocument document;
    /** Разобранные шрифты: name-таблицу встроенного файла читаем один раз на документ. */
    private final Map<PDFont, PdfFontIdentity> fontIdentities = new IdentityHashMap<>();

    public PdfBoxTextFragmentExtractor(PDDocument document) {
        this.document = document;
    }

    /** Фрагменты текста страницы (нумерация с нуля). */
    public List<TextFragment> extract(int pageIndex) throws IOException {
        if (pageIndex < 0 || pageIndex >= document.getNumberOfPages()) {
            return List.of();
        }
        return convert(readPositions(pageIndex), readLinks(pageIndex));
    }

    /**
     * Области гиперссылок страницы: прямоугольники аннотаций с адресом.
     * Координаты переводятся в систему страницы с осью Y вниз.
     */
    private List<LinkArea> readLinks(int pageIndex) {
        List<LinkArea> areas = new ArrayList<>();
        try {
            PDPage page = document.getPage(pageIndex);
            float height = page.getMediaBox().getHeight();
            for (PDAnnotation annotation : page.getAnnotations()) {
                if (!(annotation instanceof PDAnnotationLink link)) {
                    continue;
                }
                if (!(link.getAction() instanceof PDActionURI action)) {
                    continue;
                }
                String uri = action.getURI();
                PDRectangle rect = link.getRectangle();
                if (uri == null || uri.isBlank() || rect == null) {
                    continue;
                }
                areas.add(new LinkArea(rect.getLowerLeftX(), height - rect.getUpperRightY(),
                        rect.getUpperRightX(), height - rect.getLowerLeftY(), uri));
            }
        } catch (IOException | RuntimeException exception) {
            // Битые аннотации не должны ронять страницу — ссылки не критичны.
        }
        return areas;
    }

    private List<ColoredPosition> readPositions(int pageIndex) throws IOException {
        PositionCollector stripper = new PositionCollector();
        stripper.setSortByPosition(true);
        stripper.setStartPage(pageIndex + 1);
        stripper.setEndPage(pageIndex + 1);
        try {
            stripper.getText(document);
        } catch (IOException | RuntimeException exception) {
            // Битые встроенные шрифты не должны ронять конвертацию:
            // используем то, что успели собрать до ошибки.
        }
        return stripper.positions();
    }

    private List<TextFragment> convert(List<ColoredPosition> positions, List<LinkArea> links) {
        List<TextFragment> fragments = new ArrayList<>();
        for (ColoredPosition entry : positions) {
            TextPosition position = entry.position();
            String text = position.getUnicode();
            if (text == null || text.isBlank()) {
                continue;
            }
            int orientation = Math.round(position.getDir());
            float x = position.getX();
            float y = position.getY();
            // Эффективный размер глифа: getFontSizeInPt() — это исходный Tf, без
            // масштаба матрицы текста, а getHeight() у части шрифтов нулевой.
            float height = orientation == 90 || orientation == 270
                    ? Math.abs(position.getXScale())
                    : Math.abs(position.getYScale());
            if (height <= 0) {
                height = position.getHeight();
            }
            if (height <= 0) {
                height = position.getFontSizeInPt();
            }
            float run = position.getWidthDirAdj();
            if (run <= 0) {
                run = position.getWidth();
            }
            if (run <= 0) {
                run = position.getWidthOfSpace();
            }
            if (run <= 0 || height <= 0) {
                continue;
            }
            fragments.add(withLink(box(text, orientation, x, y, run, height,
                    style(position, height, entry.rgb())), links));
        }
        return fragments;
    }

    /** Проставляет ссылку, если центр фрагмента лежит в аннотации-гиперссылке. */
    private static TextFragment withLink(TextFragment fragment, List<LinkArea> links) {
        for (LinkArea area : links) {
            if (fragment.belongsTo(area.left(), area.top(), area.right(), area.bottom())) {
                return fragment.withLink(area.uri());
            }
        }
        return fragment;
    }

    /** Начертание фрагмента: гарнитура, размер, жирность, курсив и цвет. */
    private TextStyle style(TextPosition position, float size, int rgb) {
        PdfFontIdentity identity = fontIdentities.computeIfAbsent(
                position.getFont(), PdfFontIdentity::of);
        return new TextStyle(identity.name(), size, identity.bold(), identity.italic(),
                String.format("%06X", rgb & 0xFFFFFF));
    }

    /**
     * Строит габарит фрагмента в координатах страницы (Y вниз) для заданного
     * направления текста: {@code x}/{@code y} — начало строки (базовая точка
     * первой буквы), {@code run} — длина по направлению текста.
     */
    private static TextFragment box(String text, int orientation, float x, float y,
                                    float run, float height, TextStyle style) {
        return switch (orientation) {
            case 90 -> new TextFragment(text, orientation, x - height, y - run, x, y, style);
            case 180 -> new TextFragment(text, orientation, x - run, y, x, y + height, style);
            case 270 -> new TextFragment(text, orientation, x, y, x + height, y + run, style);
            default -> new TextFragment(text, orientation, x, y - height, x + run, y, style);
        };
    }

    /** Позиция текста вместе с цветом заливки в момент отрисовки. */
    private record ColoredPosition(TextPosition position, int rgb) {
    }

    /** Прямоугольник аннотации-гиперссылки и её адрес (Y вниз). */
    private record LinkArea(float left, float top, float right, float bottom, String uri) {
    }

    /** Собирает TextPosition страницы вместе с цветом текста. */
    private static final class PositionCollector extends PDFTextStripper {

        private final List<ColoredPosition> collected = new ArrayList<>();

        PositionCollector() {
            ColorOperators.register(this);
        }

        @Override
        protected void processTextPosition(TextPosition text) {
            PDColor color = getGraphicsState().getNonStrokingColor();
            int rgb = 0xFF000000;
            if (color != null) {
                try {
                    rgb = color.toRGB();
                } catch (IOException exception) {
                    rgb = 0xFF000000;
                }
            }
            collected.add(new ColoredPosition(text, rgb));
            super.processTextPosition(text);
        }

        @Override
        protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
            try {
                super.processOperator(operator, operands);
            } catch (IOException | RuntimeException exception) {
                // Битые встроенные шрифты/глифы: пропускаем только этот оператор,
                // чтобы не терять остальной текст страницы.
            }
        }

        List<ColoredPosition> positions() {
            return collected;
        }
    }
}
