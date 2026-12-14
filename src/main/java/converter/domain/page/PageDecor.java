package converter.domain.page;

import converter.domain.text.TextBlock;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Колонтитулы страницы: строки шапки и подвала, вынесенные из тела документа.
 * В DOCX они пишутся в header/footer соответствующей секции, поэтому не
 * дублируются в основном тексте.
 */
public record PageDecor(List<TextBlock> header, List<TextBlock> footer) {

    public static final PageDecor EMPTY = new PageDecor(List.of(), List.of());

    /** Служебная строка генератора PDF в верхнем колонтитуле. */
    private static final Pattern HEADER_MARK =
            Pattern.compile("^-\\*-\\s*Demonstration Powered by.*$");
    /** Номер Полиса-оферты в верхнем колонтитуле: «2 Полис-оферта № 44520052 00000099». */
    private static final Pattern HEADER_POLICY =
            Pattern.compile("^\\d+\\s+Полис-оферта №\\s*\\d+$");
    /** Номер страницы, в том числе с версией: «Версия № 1.1 Страница 3 из 3». */
    private static final Pattern FOOTER_PAGE =
            Pattern.compile("^(?:Версия № \\S+\\s*)?Страница \\d+ из \\d+$");
    private static final Pattern FOOTER_VERSION = Pattern.compile("^Версия № \\S+$");
    /** Телефон в подвале: «тел. 79008007066, эл. почта». */
    private static final Pattern FOOTER_PHONE = Pattern.compile("^тел\\..*$");
    /** Отдельная строка с адресом почты продолжает подвал. */
    private static final Pattern FOOTER_MAIL =
            Pattern.compile("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$");

    public PageDecor {
        header = List.copyOf(header);
        footer = List.copyOf(footer);
    }

    public boolean isEmpty() {
        return header.isEmpty() && footer.isEmpty();
    }

    /** Строка верхнего колонтитула. */
    public static boolean isHeader(String text) {
        String value = text.strip();
        return HEADER_MARK.matcher(value).matches()
                || HEADER_POLICY.matcher(value).matches();
    }

    /** Строка нижнего колонтитула. */
    public static boolean isFooter(String text) {
        String value = text.strip();
        return value.startsWith("Договор страхования оформлен")
                || FOOTER_PAGE.matcher(value).matches()
                || FOOTER_VERSION.matcher(value).matches()
                || FOOTER_PHONE.matcher(value).matches()
                || FOOTER_MAIL.matcher(value).matches();
    }
}
