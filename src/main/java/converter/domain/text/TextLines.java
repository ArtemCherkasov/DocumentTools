package converter.domain.text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Собирает из посимвольных фрагментов строки текста: группирует фрагменты по
 * перпендикулярной координате, ставит символы в порядке чтения с учётом поворота
 * и расставляет пробелы по разрывам вдоль направления текста.
 */
public final class TextLines {

    private static final Comparator<TextFragment> BY_TOP_ASC =
            Comparator.comparingDouble(TextFragment::top);
    private static final Comparator<TextFragment> BY_LEFT_ASC =
            Comparator.comparingDouble(TextFragment::left);
    /** Разрыв больше этого числа толщин считается границей колонки внутри строки. */
    private static final float SEGMENT_GAP_FACTOR = 2.5f;
    /** Минимальная ширина пустой вертикальной полосы, считающейся границей колонок. */
    private static final float GUTTER_MIN_WIDTH = 4f;
    /** Меньше этого разрыва граница колонки не режет строку — это слово/пробел. */
    private static final float MIN_COLUMN_SPLIT_GAP = 3f;
    /** Доля от максимального покрытия, ниже которой полоса считается пустой. */
    private static final float GUTTER_COVERAGE_RATIO = 0.12f;

    private TextLines() {
    }

    /** Строки в порядке чтения для заданного поворота текста. */
    public static List<TextLine> group(List<TextFragment> fragments, int orientation) {
        List<TextFragment> sorted = new ArrayList<>();
        for (TextFragment chunk : fragments) {
            if (!chunk.text().isBlank()) {
                sorted.add(chunk);
            }
        }
        sorted.sort(lineOrder(orientation));

        List<float[]> gutters = columnGutters(sorted, orientation);

        List<List<TextFragment>> grouped = new ArrayList<>();
        List<TextFragment> current = null;
        TextFragment anchor = null;
        for (TextFragment chunk : sorted) {
            if (anchor == null || !sameLine(anchor, chunk, orientation)) {
                current = new ArrayList<>();
                grouped.add(current);
                anchor = chunk;
            }
            current.add(chunk);
        }

        List<TextLine> lines = new ArrayList<>();
        for (List<TextFragment> group : grouped) {
            group.sort(readingOrder(orientation));
            List<TextFragment> linked = applyLinks(group, orientation);
            String text = join(linked, orientation);
            if (text == null) {
                continue;
            }
            float[] bounds = bounds(linked);
            lines.add(new TextLine(text, dominantStyle(linked), orientation,
                    bounds[0], bounds[1], bounds[2], bounds[3],
                    segments(linked, orientation, gutters)));
        }
        return lines;
    }

    /** Общий габарит фрагментов: {left, top, right, bottom}. */
    public static float[] bounds(List<TextFragment> fragments) {
        float left = Float.MAX_VALUE;
        float top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        for (TextFragment chunk : fragments) {
            left = Math.min(left, chunk.left());
            top = Math.min(top, chunk.top());
            right = Math.max(right, chunk.right());
            bottom = Math.max(bottom, chunk.bottom());
        }
        return new float[]{left, top, right, bottom};
    }

    /** Начертание, которого в наборе фрагментов больше всего (по числу символов). */
    public static TextStyle dominantStyle(List<TextFragment> fragments) {
        Map<TextStyle, Integer> weights = new HashMap<>();
        for (TextFragment chunk : fragments) {
            TextStyle style = chunk.style() == null ? TextStyle.DEFAULT : chunk.style();
            weights.merge(style, Math.max(1, chunk.text().length()), Integer::sum);
        }
        TextStyle best = TextStyle.DEFAULT;
        int bestWeight = -1;
        for (Map.Entry<TextStyle, Integer> entry : weights.entrySet()) {
            if (entry.getValue() > bestWeight) {
                best = entry.getKey();
                bestWeight = entry.getValue();
            }
        }
        return best;
    }

    private static Comparator<TextFragment> lineOrder(int orientation) {
        return switch (orientation) {
            case 90 -> BY_LEFT_ASC.thenComparing(BY_TOP_ASC.reversed());
            case 270 -> BY_LEFT_ASC.thenComparing(BY_TOP_ASC);
            case 180 -> Comparator.comparingDouble((TextFragment f) -> f.top()).reversed()
                    .thenComparing(BY_LEFT_ASC.reversed());
            default -> Comparator.comparingDouble((TextFragment f) -> f.bottom())
                    .thenComparing(BY_LEFT_ASC);
        };
    }

    private static Comparator<TextFragment> readingOrder(int orientation) {
        return switch (orientation) {
            case 90 -> BY_TOP_ASC.reversed();
            case 180 -> BY_LEFT_ASC.reversed();
            case 270 -> BY_TOP_ASC;
            default -> BY_LEFT_ASC;
        };
    }

    /**
     * Одна ли строка: у горизонтального текста сравниваем базовую линию (низ
     * габарита), а не верх. Верх зависит от размера шрифта, и строки с разными
     * кеглями на соседних базовых линиях иначе склеивались бы в одну.
     */
    private static boolean sameLine(TextFragment anchor, TextFragment chunk, int orientation) {
        float tolerance = Math.max(1f, Math.max(thickness(anchor, orientation),
                thickness(chunk, orientation)) * 0.15f);
        return Math.abs(baseline(anchor, orientation) - baseline(chunk, orientation)) <= tolerance;
    }

    /** Координата базовой линии поперёк направления текста. */
    private static float baseline(TextFragment chunk, int orientation) {
        return switch (orientation) {
            case 90 -> chunk.right();
            case 270 -> chunk.left();
            case 180 -> chunk.top();
            default -> chunk.bottom();
        };
    }

    private static float thickness(TextFragment chunk, int orientation) {
        boolean vertical = orientation == 90 || orientation == 270;
        return vertical ? chunk.right() - chunk.left() : chunk.bottom() - chunk.top();
    }

    private static String join(List<TextFragment> line, int orientation) {
        return append(line, orientation, null, null);
    }

    /**
     * Собирает текст строки и запоминает диапазоны символов каждого фрагмента
     * (в массивах {@code starts}/{@code ends}, если они переданы).
     */
    private static String append(List<TextFragment> line, int orientation,
                                 int[] starts, int[] ends) {
        StringBuilder text = new StringBuilder();
        TextFragment previous = null;
        for (int i = 0; i < line.size(); i++) {
            TextFragment chunk = line.get(i);
            String value = chunk.text().trim();
            if (starts != null) {
                starts[i] = -1;
            }
            if (value.isEmpty()) {
                continue;
            }
            if (previous != null && needsSpace(previous, chunk, orientation)) {
                text.append(' ');
            }
            if (starts != null) {
                starts[i] = text.length();
            }
            text.append(value);
            if (ends != null) {
                ends[i] = text.length();
            }
            previous = chunk;
        }
        return text.length() == 0 ? null : text.toString();
    }

    /**
     * Проставляет фрагментам адреса ссылок: распознанные URL и почта плюс уже
     * найденные аннотации PDF (у них приоритет).
     */
    private static List<TextFragment> applyLinks(List<TextFragment> line, int orientation) {
        int[] starts = new int[line.size()];
        int[] ends = new int[line.size()];
        String text = append(line, orientation, starts, ends);
        if (text == null) {
            return line;
        }
        List<Links.Match> matches = Links.detect(text);
        if (matches.isEmpty()) {
            return line;
        }
        List<TextFragment> linked = new ArrayList<>(line.size());
        for (int i = 0; i < line.size(); i++) {
            TextFragment chunk = line.get(i);
            String link = chunk.link();
            if (link == null && starts[i] >= 0) {
                for (Links.Match match : matches) {
                    if (starts[i] < match.end() && ends[i] > match.start()) {
                        link = match.uri();
                        break;
                    }
                }
            }
            linked.add(link == null ? chunk : chunk.withLink(link));
        }
        return linked;
    }

    private static boolean needsSpace(TextFragment previous, TextFragment current, int orientation) {
        float thickness = Math.max(thickness(previous, orientation), thickness(current, orientation));
        return gap(previous, current, orientation) > thickness * 0.2f;
    }

    /** Разрыв вдоль направления текста между двумя фрагментами. */
    private static float gap(TextFragment previous, TextFragment current, int orientation) {
        return switch (orientation) {
            case 90 -> previous.top() - current.bottom();
            case 180 -> previous.left() - current.right();
            case 270 -> current.top() - previous.bottom();
            default -> current.left() - previous.right();
        };
    }

    /**
     * Пустые вертикальные полосы страницы/ячейки — границы колонок текста.
     * Слово-разрывы в одной строке перекрываются словами других строк, а межколоночный
     * жёлоб остаётся почти не перекрытым на всей высоте блока, поэтому его видно по
     * накопленному покрытию оси.
     *
     * @return интервалы {@code {начало, конец}} вдоль направления текста; пустой
     * список, если текст однородный или данных для колонок недостаточно
     */
    public static List<float[]> columnGutters(List<TextFragment> fragments, int orientation) {
        if (fragments.size() < 4) {
            return List.of();
        }
        boolean vertical = orientation == 90 || orientation == 270;
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        Set<Long> baselines = new HashSet<>();
        for (TextFragment chunk : fragments) {
            float start = vertical ? chunk.top() : chunk.left();
            float end = vertical ? chunk.bottom() : chunk.right();
            min = Math.min(min, start);
            max = Math.max(max, end);
            baselines.add((long) Math.round(baseline(chunk, orientation) * 2f));
        }
        // Границы колонок ищутся только для многострочного текста: у одной строки
        // любая дырка между словами выглядит как пустая полоса.
        if (baselines.size() < 3 || max - min < 20f) {
            return List.of();
        }
        int size = (int) Math.ceil(max - min) + 1;
        int[] cover = new int[size];
        for (TextFragment chunk : fragments) {
            float start = (vertical ? chunk.top() : chunk.left()) - min;
            float end = (vertical ? chunk.bottom() : chunk.right()) - min;
            int from = Math.max(0, (int) Math.floor(start));
            int to = Math.min(size, (int) Math.ceil(end));
            for (int i = from; i < to; i++) {
                cover[i]++;
            }
        }
        int maxCover = 0;
        for (int value : cover) {
            maxCover = Math.max(maxCover, value);
        }
        int threshold = Math.max(1, Math.round(maxCover * GUTTER_COVERAGE_RATIO));
        List<float[]> gutters = new ArrayList<>();
        int runStart = -1;
        for (int i = 0; i < size; i++) {
            boolean free = cover[i] <= threshold;
            if (free && runStart < 0) {
                runStart = i;
            } else if (!free && runStart >= 0) {
                addGutter(gutters, min, runStart, i, size);
                runStart = -1;
            }
        }
        if (runStart >= 0) {
            addGutter(gutters, min, runStart, size, size);
        }
        return gutters;
    }

    private static void addGutter(List<float[]> gutters, float min, int from, int to, int size) {
        // Полосы у самого края контента — это поля, а не границы колонок.
        if (from == 0 || to >= size) {
            return;
        }
        float start = min + from;
        float end = min + to;
        if (end - start >= GUTTER_MIN_WIDTH) {
            gutters.add(new float[]{start, end});
        }
    }

    /** Делит строку на колонки по пустым вертикальным полосам и считает их габариты. */
    private static List<TextSegment> segments(List<TextFragment> line, int orientation,
                                              List<float[]> gutters) {
        List<TextSegment> segments = new ArrayList<>();
        List<TextFragment> current = new ArrayList<>();
        for (TextFragment chunk : line) {
            if (!current.isEmpty()
                    && isSegmentBreak(current.get(current.size() - 1), chunk, orientation,
                    gutters)) {
                addSegment(segments, current, orientation);
                current = new ArrayList<>();
            }
            current.add(chunk);
        }
        if (!current.isEmpty()) {
            addSegment(segments, current, orientation);
        }
        return segments;
    }

    private static boolean isSegmentBreak(TextFragment previous, TextFragment current,
                                          int orientation, List<float[]> gutters) {
        // Ссылка — отдельный фрагмент: её надо обернуть в гиперссылку целиком.
        if (!Objects.equals(previous.link(), current.link())) {
            return true;
        }
        float gap = gap(previous, current, orientation);
        if (gap <= 0) {
            return false;
        }
        if (!gutters.isEmpty() && gap >= MIN_COLUMN_SPLIT_GAP) {
            float[] interval = gapInterval(previous, current, orientation);
            for (float[] gutter : gutters) {
                float center = (gutter[0] + gutter[1]) / 2f;
                if (center > interval[0] && center < interval[1]) {
                    return true;
                }
            }
        }
        float thickness = Math.max(1f,
                Math.max(thickness(previous, orientation), thickness(current, orientation)));
        return gap > thickness * SEGMENT_GAP_FACTOR;
    }

    /** Незанятый вдоль направления текста интервал между фрагментами: {начало, конец}. */
    private static float[] gapInterval(TextFragment previous, TextFragment current,
                                       int orientation) {
        return switch (orientation) {
            case 90 -> new float[]{current.bottom(), previous.top()};
            case 180 -> new float[]{current.right(), previous.left()};
            case 270 -> new float[]{previous.bottom(), current.top()};
            default -> new float[]{previous.right(), current.left()};
        };
    }

    private static void addSegment(List<TextSegment> segments, List<TextFragment> chunks,
                                   int orientation) {
        String text = join(chunks, orientation);
        if (text == null) {
            return;
        }
        float[] bounds = bounds(chunks);
        segments.add(new TextSegment(text, bounds[0], bounds[1], bounds[2], bounds[3],
                TextAlignment.LEFT, link(chunks), spans(chunks, orientation)));
    }

    /**
     * Разбиение текста сегмента на участки с одинаковым начертанием: внутри
     * строки могут встретиться курсивные/жирные слова и слова другого кегля.
     */
    private static List<TextSpan> spans(List<TextFragment> chunks, int orientation) {
        List<TextSpan> spans = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        TextStyle currentStyle = null;
        TextFragment previous = null;
        for (TextFragment chunk : chunks) {
            String value = chunk.text().trim();
            if (value.isEmpty()) {
                continue;
            }
            if (previous != null && needsSpace(previous, chunk, orientation)
                    && current.length() > 0) {
                current.append(' ');
            }
            TextStyle style = chunk.style() == null ? TextStyle.DEFAULT : chunk.style();
            if (currentStyle == null) {
                currentStyle = style;
            } else if (!currentStyle.equals(style)) {
                flushSpan(spans, current, currentStyle);
                currentStyle = style;
            }
            current.append(value);
            previous = chunk;
        }
        flushSpan(spans, current, currentStyle);
        return spans;
    }

    private static void flushSpan(List<TextSpan> spans, StringBuilder text, TextStyle style) {
        if (text.length() == 0) {
            return;
        }
        spans.add(new TextSpan(text.toString(), style == null ? TextStyle.DEFAULT : style));
        text.setLength(0);
    }

    /** Адрес ссылки сегмента: все его фрагменты — одна ссылка (иначе null). */
    private static String link(List<TextFragment> chunks) {
        String link = null;
        for (TextFragment chunk : chunks) {
            if (chunk.text().isBlank()) {
                continue;
            }
            if (link == null) {
                link = chunk.link();
            }
            if (!Objects.equals(link, chunk.link())) {
                return null;
            }
        }
        return link;
    }
}
