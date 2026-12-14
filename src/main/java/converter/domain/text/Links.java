package converter.domain.text;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Распознавание ссылок в тексте строки: URL, www-адреса и адреса почты. */
final class Links {

    private static final Pattern URL =
            Pattern.compile("(?i)(?:https?://|www\\.)[^\\s<>\"«»]+");
    private static final Pattern EMAIL =
            Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}");
    /** Знаки, которые обычно прилипают к ссылке в конце предложения. */
    private static final String TRAILING = ".,;:!?)]}»\"'";

    private Links() {
    }

    /** Ссылки в тексте в порядке появления. */
    static List<Match> detect(String text) {
        List<Match> matches = new ArrayList<>();
        Matcher url = URL.matcher(text);
        while (url.find()) {
            int end = trimEnd(text, url.start(), url.end());
            if (end > url.start()) {
                matches.add(new Match(url.start(), end, target(text.substring(url.start(), end))));
            }
        }
        Matcher email = EMAIL.matcher(text);
        while (email.find()) {
            if (overlaps(matches, email.start(), email.end())) {
                continue;
            }
            matches.add(new Match(email.start(), email.end(),
                    "mailto:" + text.substring(email.start(), email.end())));
        }
        matches.sort((first, second) -> Integer.compare(first.start(), second.start()));
        return matches;
    }

    private static int trimEnd(String text, int start, int end) {
        int value = end;
        while (value > start && TRAILING.indexOf(text.charAt(value - 1)) >= 0) {
            value--;
        }
        return value;
    }

    /** Адрес перехода: у адреса без схемы подставляем http, у почты — mailto. */
    private static String target(String value) {
        return value.regionMatches(true, 0, "www.", 0, 4) ? "http://" + value : value;
    }

    private static boolean overlaps(List<Match> matches, int start, int end) {
        for (Match match : matches) {
            if (start < match.end() && end > match.start()) {
                return true;
            }
        }
        return false;
    }

    /** Найденная ссылка: диапазон символов в тексте и адрес для перехода. */
    record Match(int start, int end, String uri) {
    }
}
