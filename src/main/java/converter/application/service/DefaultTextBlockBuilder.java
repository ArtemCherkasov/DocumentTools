package converter.application.service;

import converter.domain.geometry.Box;
import converter.domain.table.TableCell;
import converter.domain.table.TableGraph;
import converter.domain.text.TextAlignment;
import converter.domain.text.TextBlock;
import converter.domain.text.TextFragment;
import converter.domain.text.TextLine;
import converter.domain.text.TextLines;
import converter.domain.text.TextNumbering;
import converter.domain.text.TextSegment;
import converter.domain.text.TextSpan;
import converter.domain.text.TextStyle;
import converter.port.text.TextBlockBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Собирает текст вне таблиц в блоки-абзацы. Фрагменты, попавшие в габариты
 * таблиц, отбрасываются — их обрабатывает {@link DefaultTextBinder}.
 *
 * Текст страницы разбивается на колонки по пустым вертикальным коридорам и
 * читается последовательно: вся колонка сверху вниз, затем следующая. Внутри
 * колонки соседние строки склеиваются в абзац, пока не начинается новая
 * логическая строка (нумерованный или «кричащий» заголовок), пока разрыв по Y
 * не превысит высоту строки и пока предыдущая строка не окажется узкой
 * (подзаголовок/сноска между колонками и полями).
 *
 * Дополнительно определяет выравнивание колонок: если правые края фрагментов
 * совпадают у нескольких строк или с правым краем контента страницы, фрагмент
 * считается право-выровненным (так переносятся суммы из исходного PDF).
 */
public final class DefaultTextBlockBuilder implements TextBlockBuilder {

    /** Строка короче этой доли медианной длины строки колонки — подзаголовок/сноска. */
    private static final float NARROW_LINE_RATIO = 0.5f;
    /** Минимум строк в колонке: иначе это не колонка, а случайный узкий коридор. */
    private static final int MIN_BAND_LINES = 3;
    /** Минимальная ширина локальной колонки и коридора между ними, в пунктах. */
    private static final float MIN_LOCAL_BAND_WIDTH = 20f;
    private static final float MIN_LOCAL_GUTTER_WIDTH = 6f;
    /** Нумерованный заголовок: «3.3.2.1.», «1.2.» и т.п. */
    private static final Pattern NUMBERED_HEADING = Pattern.compile("^\\d+(\\.\\d+)+\\.?\\s");
    /** Минимум букв, чтобы «кричащий» заголовок не ловил односимвольные обозначения. */
    private static final int SCREAMING_MIN_LETTERS = 4;
    private static final int[] ORIENTATIONS = {0, 90, 180, 270};

    @Override
    public List<TextBlock> build(int pageIndex, List<TextFragment> fragments,
                                 List<TableGraph> tables) {
        List<TextFragment> free = outsideTables(fragments, tables);
        if (free.isEmpty()) {
            return List.of();
        }

        Map<Integer, List<TextFragment>> byOrientation = byOrientation(free);
        List<BlockDraft> drafts = new ArrayList<>();
        for (int orientation : ORIENTATIONS) {
            List<TextFragment> group = byOrientation.get(orientation);
            if (group == null) {
                continue;
            }
            List<TextLine> lines = TextLines.group(group, orientation);
            if (!lines.isEmpty()) {
                drafts.addAll(orientation == 0
                        ? bandDrafts(lines, group)
                        : drafts(lines, orientation));
            }
        }

        PageEdges edges = PageEdges.of(drafts);
        List<TextBlock> blocks = new ArrayList<>(drafts.size());
        for (BlockDraft draft : drafts) {
            blocks.add(toBlock(pageIndex, draft, edges));
        }
        return blocks;
    }

    private static List<TextFragment> outsideTables(List<TextFragment> fragments,
                                                    List<TableGraph> tables) {
        List<TextFragment> free = new ArrayList<>();
        for (TextFragment fragment : fragments) {
            if (!insideAnyCell(fragment, tables)) {
                free.add(fragment);
            }
        }
        return free;
    }

    /**
     * Фрагмент считается табличным, только если он лежит внутри реальной ячейки.
     * В габаритах таблицы могут быть области без рамок и ячеек (например,
     * правая половина нижних строк) — их текст должен остаться свободным,
     * иначе он теряется.
     */
    private static boolean insideAnyCell(TextFragment fragment, List<TableGraph> tables) {
        for (TableGraph table : tables) {
            Box bounds = table.bounds();
            if (bounds == null || !fragment.belongsTo(bounds)) {
                continue;
            }
            for (TableCell cell : table.getMergeRectangles()) {
                if (fragment.belongsTo(cell.bounds())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Map<Integer, List<TextFragment>> byOrientation(List<TextFragment> fragments) {
        Map<Integer, List<TextFragment>> groups = new LinkedHashMap<>();
        for (TextFragment fragment : fragments) {
            groups.computeIfAbsent(fragment.orientation(), key -> new ArrayList<>()).add(fragment);
        }
        return groups;
    }

    /**
     * Абзацы страницы с учётом колонок. Сначала пробуем колонки на всю страницу
     * (длинные многоколоночные страницы «Правил»). Если их нет, страница режется
     * по большим разрывам Y на группы, и внутри каждой группы ищутся свои
     * колонки — так читаются локальные блоки вроде «КОНТАКТЫ» на несколько
     * колонок в подвале страницы.
     */
    private static List<BlockDraft> bandDrafts(List<TextLine> lines, List<TextFragment> fragments) {
        List<float[]> pageBands = columnBands(fragments);
        if (pageBands.size() > 1) {
            List<BlockDraft> pageDrafts = bandDrafts(lines, pageBands, MIN_BAND_LINES);
            if (pageDrafts != null) {
                return pageDrafts;
            }
        }

        List<BlockDraft> drafts = new ArrayList<>();
        for (List<TextLine> group : verticalGroups(lines)) {
            List<TextFragment> groupFragments = fragmentsIn(group, fragments);
            List<float[]> localBands = strictBands(groupFragments);
            List<BlockDraft> localDrafts = localBands.size() > 2
                    ? localBandDrafts(groupFragments, localBands)
                    : null;
            drafts.addAll(localDrafts != null ? localDrafts : drafts(group, 0));
        }
        return drafts;
    }

    /**
     * Абзацы локальных колонок: фрагменты группы раскладываются по полосам и
     * каждая полоса собирается в строки заново (сегменты уже строки слишком
     * крупны для узких колонок). {@code null}, если полоса пустая.
     */
    private static List<BlockDraft> localBandDrafts(List<TextFragment> fragments,
                                                    List<float[]> bands) {
        List<List<TextFragment>> byBand = new ArrayList<>(bands.size());
        for (int i = 0; i < bands.size(); i++) {
            byBand.add(new ArrayList<>());
        }
        for (TextFragment fragment : fragments) {
            float center = (fragment.left() + fragment.right()) / 2f;
            byBand.get(nearestFragmentBand(bands, center)).add(fragment);
        }
        List<BlockDraft> drafts = new ArrayList<>();
        for (List<TextFragment> band : byBand) {
            if (band.isEmpty()) {
                return null;
            }
            drafts.addAll(drafts(TextLines.group(band, 0), 0));
        }
        return drafts;
    }

    /** Ближайшая полоса к точке. */
    private static int nearestFragmentBand(List<float[]> bands, float point) {
        int best = 0;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < bands.size(); i++) {
            float[] band = bands.get(i);
            float distance = point < band[0] ? band[0] - point
                    : point > band[1] ? point - band[1] : 0f;
            if (distance < bestDistance) {
                best = i;
                bestDistance = distance;
            }
        }
        return best;
    }

    /**
     * Абзацы по заданным полосам: сегменты каждой строки расходятся по своим
     * колонкам, блоки идут полоса за полосой. {@code null}, если полосы
     * оказались случайными (в полосе меньше {@code minLines} строк).
     */
    private static List<BlockDraft> bandDrafts(List<TextLine> lines, List<float[]> bands,
                                               int minLines) {
        List<List<TextLine>> byBand = new ArrayList<>(bands.size());
        for (int i = 0; i < bands.size(); i++) {
            byBand.add(new ArrayList<>());
        }
        for (TextLine line : lines) {
            List<List<TextSegment>> parts = new ArrayList<>(bands.size());
            for (int i = 0; i < bands.size(); i++) {
                parts.add(new ArrayList<>());
            }
            for (TextSegment segment : line.segments()) {
                parts.get(nearestBand(bands, segment)).add(segment);
            }
            for (int i = 0; i < bands.size(); i++) {
                if (!parts.get(i).isEmpty()) {
                    byBand.get(i).add(part(line, parts.get(i)));
                }
            }
        }

        List<List<TextLine>> nonEmpty = new ArrayList<>(bands.size());
        for (List<TextLine> band : byBand) {
            if (!band.isEmpty()) {
                nonEmpty.add(band);
            }
        }
        if (nonEmpty.size() < 2) {
            return null;
        }
        for (List<TextLine> band : nonEmpty) {
            if (band.size() < minLines) {
                return null;
            }
        }

        List<BlockDraft> drafts = new ArrayList<>();
        for (List<TextLine> band : nonEmpty) {
            drafts.addAll(drafts(band, 0));
        }
        return drafts;
    }

    /** Группы строк между большими разрывами Y (аналог Y-cut). */
    private static List<List<TextLine>> verticalGroups(List<TextLine> lines) {
        List<List<TextLine>> groups = new ArrayList<>();
        List<TextLine> current = new ArrayList<>();
        for (TextLine line : lines) {
            if (!current.isEmpty()
                    && isVerticalCut(current.get(current.size() - 1), line)) {
                groups.add(current);
                current = new ArrayList<>();
            }
            current.add(line);
        }
        if (!current.isEmpty()) {
            groups.add(current);
        }
        return groups;
    }

    /** Разрыв больше двух высот строк — граница логических блоков страницы. */
    private static boolean isVerticalCut(TextLine previous, TextLine current) {
        float height = Math.max(previous.thickness(), current.thickness());
        return height > 0 && current.top() - previous.bottom() > 2f * height;
    }

    /** Фрагменты, попавшие в вертикальный диапазон группы строк. */
    private static List<TextFragment> fragmentsIn(List<TextLine> group,
                                                  List<TextFragment> fragments) {
        float top = Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        for (TextLine line : group) {
            top = Math.min(top, line.top());
            bottom = Math.max(bottom, line.bottom());
        }
        List<TextFragment> inside = new ArrayList<>();
        for (TextFragment fragment : fragments) {
            float center = (fragment.top() + fragment.bottom()) / 2f;
            if (center >= top && center <= bottom) {
                inside.add(fragment);
            }
        }
        return inside;
    }

    /**
     * Локальные колонки группы: коридоры, которые не пересекает ни один
     * фрагмент. Порог строгий (полное отсутствие текста), чтобы неровные концы
     * строк одноколоночного текста не делили абзац на «колонки».
     */
    private static List<float[]> strictBands(List<TextFragment> fragments) {
        if (fragments.size() < 4) {
            return List.of();
        }
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (TextFragment fragment : fragments) {
            min = Math.min(min, fragment.left());
            max = Math.max(max, fragment.right());
        }
        if (max - min < MIN_LOCAL_BAND_WIDTH) {
            return List.of();
        }
        int size = (int) Math.ceil(max - min) + 1;
        boolean[] covered = new boolean[size];
        for (TextFragment fragment : fragments) {
            int from = Math.max(0, (int) Math.floor(fragment.left() - min));
            int to = Math.min(size, (int) Math.ceil(fragment.right() - min));
            for (int i = from; i < to; i++) {
                covered[i] = true;
            }
        }
        List<float[]> gutters = new ArrayList<>();
        int runStart = -1;
        for (int i = 0; i < size; i++) {
            if (!covered[i] && runStart < 0) {
                runStart = i;
            } else if (covered[i] && runStart >= 0) {
                addLocalGutter(gutters, min, runStart, i, size);
                runStart = -1;
            }
        }
        if (runStart >= 0) {
            addLocalGutter(gutters, min, runStart, size, size);
        }
        return bandsFromGutters(min, max, gutters);
    }

    private static void addLocalGutter(List<float[]> gutters, float min, int from, int to, int size) {
        // Коридоры у самого края контента — это поля, а не границы колонок.
        if (from == 0 || to >= size || to - from < MIN_LOCAL_GUTTER_WIDTH) {
            return;
        }
        gutters.add(new float[]{min + from, min + to});
    }

    /** Колонки страницы: интервалы {@code {left, right}} между пустыми коридорами. */
    private static List<float[]> columnBands(List<TextFragment> fragments) {
        List<float[]> gutters = TextLines.columnGutters(fragments, 0);
        if (gutters.isEmpty()) {
            return List.of();
        }
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (TextFragment fragment : fragments) {
            min = Math.min(min, fragment.left());
            max = Math.max(max, fragment.right());
        }
        return bandsFromGutters(min, max, gutters);
    }

    private static List<float[]> bandsFromGutters(float min, float max, List<float[]> gutters) {
        List<float[]> bands = new ArrayList<>();
        float start = min;
        for (float[] gutter : gutters) {
            if (gutter[0] > start) {
                bands.add(new float[]{start, gutter[0]});
            }
            start = Math.max(start, gutter[1]);
        }
        if (max > start) {
            bands.add(new float[]{start, max});
        }
        return bands.size() < 2 ? List.of() : bands;
    }

    /** Колонка, на которую приходится большая часть сегмента; иначе — ближайшая. */
    private static int nearestBand(List<float[]> bands, TextSegment segment) {
        int best = 0;
        float bestOverlap = -Float.MAX_VALUE;
        for (int i = 0; i < bands.size(); i++) {
            float[] band = bands.get(i);
            float overlap = Math.min(segment.right(), band[1])
                    - Math.max(segment.left(), band[0]);
            if (overlap > bestOverlap) {
                best = i;
                bestOverlap = overlap;
            }
        }
        return best;
    }

    /** Часть строки внутри одной колонки: только её сегменты и их габарит. */
    private static TextLine part(TextLine line, List<TextSegment> segments) {
        if (segments.size() == line.segments().size()) {
            return line;
        }
        float left = Float.MAX_VALUE;
        float top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        StringBuilder text = new StringBuilder();
        for (TextSegment segment : segments) {
            left = Math.min(left, segment.left());
            top = Math.min(top, segment.top());
            right = Math.max(right, segment.right());
            bottom = Math.max(bottom, segment.bottom());
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(segment.text());
        }
        return new TextLine(text.toString(), styleOfSegments(segments, line.style()),
                line.orientation(), left, top, right, bottom, segments,
                line.segments().get(0) == segments.get(0) ? line.numbering() : null);
    }

    /** Преобладающее начертание по выбранным сегментам строки. */
    private static TextStyle styleOfSegments(List<TextSegment> segments, TextStyle fallback) {
        Map<TextStyle, Integer> weights = new HashMap<>();
        for (TextSegment segment : segments) {
            if (segment.spans().isEmpty()) {
                weights.merge(fallback, Math.max(1, segment.text().length()), Integer::sum);
                continue;
            }
            for (TextSpan span : segment.spans()) {
                weights.merge(span.style(), Math.max(1, span.text().length()), Integer::sum);
            }
        }
        TextStyle best = fallback;
        int bestWeight = -1;
        for (Map.Entry<TextStyle, Integer> entry : weights.entrySet()) {
            if (entry.getValue() > bestWeight) {
                best = entry.getKey();
                bestWeight = entry.getValue();
            }
        }
        return best;
    }

    /** Абзацы одного потока строк в порядке чтения (сверху вниз вдоль направления). */
    private static List<BlockDraft> drafts(List<TextLine> lines, int orientation) {
        if (lines.isEmpty()) {
            return List.of();
        }
        float narrowLimit = narrowLimit(lines, orientation);
        List<BlockDraft> drafts = new ArrayList<>();
        List<TextLine> current = new ArrayList<>();
        for (TextLine line : lines) {
            if (!current.isEmpty()
                    && !sameBlock(current.get(current.size() - 1), line, orientation, narrowLimit)) {
                drafts.add(draft(current, orientation));
                current = new ArrayList<>();
            }
            current.add(line);
        }
        if (!current.isEmpty()) {
            drafts.add(draft(current, orientation));
        }
        return drafts;
    }

    /**
     * Черновик абзаца: текст остаётся как в PDF, включая маркеры и номера,
     * чтобы не терять их стиль и позицию при сборке строк с колонками.
     */
    private static BlockDraft draft(List<TextLine> lines, int orientation) {
        return new BlockDraft(lines, orientation);
    }

    /** Порог «узкой» строки — половина медианной длины строки потока; 0 — не применяем. */
    private static float narrowLimit(List<TextLine> lines, int orientation) {
        if (lines.size() < 2) {
            return 0f;
        }
        float[] lengths = new float[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            lengths[i] = length(lines.get(i), orientation);
        }
        Arrays.sort(lengths);
        float median = lengths[lengths.length / 2];
        return median > 0 ? median * NARROW_LINE_RATIO : 0f;
    }

    /** Длина строки вдоль направления текста. */
    private static float length(TextLine line, int orientation) {
        boolean vertical = orientation == 90 || orientation == 270;
        return vertical ? line.bottom() - line.top() : line.right() - line.left();
    }

    /**
     * Соседние строки — один абзац, если совпадают начертание, отступ и
     * межстрочный зазор. Строка-заголовок начинает новый абзац, после узкой
     * строки (подзаголовок/сноска) абзац закрывается, а разрыв по Y больше
     * высоты строки — аналог Y-cut.
     */
    private static boolean sameBlock(TextLine previous, TextLine current,
                                     int orientation, float narrowLimit) {
        if (!previous.style().equals(current.style())) {
            return false;
        }
        if (startsLogicalBlock(current)) {
            return false;
        }
        if (isNarrowHeading(previous, current, narrowLimit, orientation)) {
            return false;
        }
        if (narrowLimit > 0 && length(previous, orientation) <= narrowLimit) {
            return false;
        }
        boolean vertical = orientation == 90 || orientation == 270;
        float shift = vertical
                ? Math.abs(current.top() - previous.top())
                : Math.abs(current.left() - previous.left());
        float size = Math.max(previous.style().fontSize(), current.style().fontSize());
        if (shift > Math.max(2.0f * size, previous.thickness())) {
            return false;
        }
        float gap = switch (orientation) {
            case 90 -> previous.left() - current.right();
            case 180 -> previous.right() - current.left();
            case 270 -> current.left() - previous.right();
            default -> current.top() - previous.bottom();
        };
        float height = Math.max(previous.thickness(), current.thickness());
        return gap <= height;
    }

    /**
     * Строка начинает новый логический блок: нумерованный заголовок
     * («3.3.2.1. …»), «кричащий» заголовок (капслок) или строка-подпись с
     * двоеточием на конце.
     */
    private static boolean startsLogicalBlock(TextLine line) {
        String text = line.text().strip();
        if (text.isEmpty()) {
            return false;
        }
        return isNumberedHeading(text)
                || endsWithColon(text)
                || isScreaming(text);
    }

    /**
     * Нумерованный заголовок: «3.3.2.1. …». Ссылка на пункт посреди фразы
     * («…предусмотренном п. 7.5.2.2. Правил;») заголовком не считается —
     * хвостовые запятая, точка с запятой и дефис выдают продолжение фразы.
     */
    private static boolean isNumberedHeading(String text) {
        if (!NUMBERED_HEADING.matcher(text).find()) {
            return false;
        }
        char last = text.charAt(text.length() - 1);
        return last != ',' && last != ';' && last != ':' && last != '-';
    }

    /** Двоеточие в конце — подпись/заголовок; режем только строки с заглавной буквы. */
    private static boolean endsWithColon(String text) {
        if (!text.endsWith(":")) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char symbol = text.charAt(i);
            if (Character.isLetterOrDigit(symbol)) {
                return Character.isUpperCase(symbol) || Character.isDigit(symbol);
            }
        }
        return false;
    }

    /**
     * Узкая короткая строка — подзаголовок/сноска между колонками и полями.
     * Заголовком считаем только осмысленную строку: она идёт после законченного
     * предложения, начинается с заглавной буквы и не обрывается на знаке
     * продолжения — иначе это хвост предыдущего абзаца.
     */
    private static boolean isNarrowHeading(TextLine previous, TextLine current,
                                           float narrowLimit, int orientation) {
        if (narrowLimit <= 0 || length(current, orientation) > narrowLimit) {
            return false;
        }
        String text = current.text().strip();
        if (text.isEmpty() || !Character.isUpperCase(text.charAt(0))) {
            return false;
        }
        char last = text.charAt(text.length() - 1);
        if (last == ',' || last == ';' || last == '-') {
            return false;
        }
        return endsSentence(previous.text());
    }

    /** Строка заканчивает предложение — после неё может начинаться подзаголовок. */
    private static boolean endsSentence(String text) {
        String value = text.strip();
        if (value.isEmpty()) {
            return true;
        }
        char last = value.charAt(value.length() - 1);
        return last == '.' || last == '!' || last == '?' || last == ';' || last == ':';
    }

    private static boolean isScreaming(String text) {
        int letters = 0;
        int upper = 0;
        for (int i = 0; i < text.length(); i++) {
            char symbol = text.charAt(i);
            if (Character.isLetter(symbol)) {
                letters++;
                if (Character.isUpperCase(symbol)) {
                    upper++;
                }
            }
        }
        return letters >= SCREAMING_MIN_LETTERS && letters == upper;
    }

    private static TextBlock toBlock(int pageIndex, BlockDraft draft, PageEdges edges) {
        List<TextLine> lines = new ArrayList<>();
        for (TextLine line : draft.lines()) {
            lines.add(align(line, edges));
        }

        float left = Float.MAX_VALUE;
        float top = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        float bottom = -Float.MAX_VALUE;
        for (TextLine line : lines) {
            left = Math.min(left, line.left());
            top = Math.min(top, line.top());
            right = Math.max(right, line.right());
            bottom = Math.max(bottom, line.bottom());
        }
        return new TextBlock(pageIndex, left, top, right, bottom, draft.orientation(),
                lines, lines.get(0).style());
    }

    /** Проставляет фрагментам строки выравнивание по общим правым краям страницы. */
    private static TextLine align(TextLine line, PageEdges edges) {
        List<TextSegment> source = line.segments();
        List<TextSegment> segments = new ArrayList<>(source.size());
        for (int i = 0; i < source.size(); i++) {
            TextSegment segment = source.get(i);
            TextAlignment alignment = i > 0 && edges.isRightEdge(segment.right(), line.orientation())
                    ? TextAlignment.RIGHT
                    : TextAlignment.LEFT;
            segments.add(new TextSegment(segment.text(), segment.left(), segment.top(),
                    segment.right(), segment.bottom(), alignment, segment.link(), segment.spans()));
        }
        return new TextLine(line.text(), line.style(), line.orientation(),
                line.left(), line.top(), line.right(), line.bottom(), segments, line.numbering());
    }

    /** Черновик абзаца до определения выравнивания. */
    private record BlockDraft(List<TextLine> lines, int orientation) {
        private BlockDraft {
            lines = List.copyOf(lines);
        }
    }

    /** Общие правые края сегментов на странице. */
    private static final class PageEdges {

        private final Map<Long, Integer> rightCounts = new HashMap<>();
        private float maxRight = -Float.MAX_VALUE;

        static PageEdges of(List<BlockDraft> drafts) {
            PageEdges edges = new PageEdges();
            for (BlockDraft draft : drafts) {
                for (TextLine line : draft.lines()) {
                    List<TextSegment> segments = line.segments();
                    for (int i = 0; i < segments.size(); i++) {
                        TextSegment segment = segments.get(i);
                        // Первый фрагмент строки — подпись колонки: его правый край
                        // не считаем общим краем значений (иначе случайные совпадения).
                        if (i == 0) {
                            continue;
                        }
                        edges.rightCounts.merge((long) Math.round(segment.right()), 1, Integer::sum);
                        edges.maxRight = Math.max(edges.maxRight, segment.right());
                    }
                }
            }
            return edges;
        }

        /** Правый край повторяется у нескольких сегментов или совпадает с краем контента. */
        boolean isRightEdge(float right, int orientation) {
            if (orientation == 90 || orientation == 270) {
                return false;
            }
            return rightCounts.getOrDefault((long) Math.round(right), 0) >= 2
                    || Math.abs(right - maxRight) <= 1.5f;
        }
    }
}
