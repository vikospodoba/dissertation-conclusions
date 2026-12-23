package ru.mirea.dissertation.documents.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Heading-bounded source passages. Each span addresses an unchanged physical page. */
public final class SectionPassages {
    private SectionPassages() {}
    public record Page(int number, String text, boolean readable) {}
    public record Span(int page, int start, int end) {}
    public record Passage(String field, List<Span> spans, boolean incomplete) {
        public Passage { spans = List.copyOf(spans); }
    }
    private static final Pattern HEADING = Pattern.compile(
            "(?imu)^\\h*(?:\\d+[.)]\\h*)?(?<heading>"
            + "Научная\\s+новизна|Теоретическая\\s+(?:и\\s+практическая\\s+)?значимость|"
            + "Практическая\\s+значимость|Достоверность\\s+(?:полученных\\s+)?результатов|"
            + "(?:Основные\\s+)?(?:научные\\s+)?[Пп]оложения[^\\r\\n]{0,80}(?:защит[уы])|"
            + "Публикации\\s+и\\s+личный\\s+вклад[^\\r\\n.]*|Личный\\s+вклад[^\\r\\n.]*|"
            + "Личное\\s+участие\\s+автора[^\\r\\n.]*|Участие\\s+автора\\s+в\\s+получении[^\\r\\n.]*|"
            + "Актуальность|Цель\\s+(?:диссертационной\\s+)?работы|Задачи\\s+(?:диссертационной\\s+)?работы|"
            + "Объект(?:ом)?\\s+исследования|Предмет(?:ом)?\\s+исследования|Методы\\s+исследования|"
            + "Апробация\\s+(?:работы|результатов)|Публикации\\h*(?=\\r?$)|Публикации\\s+по\\s+теме|Соответствие\\s+паспорту|Структура\\s+и\\s+об[ъь][её]м|"
            + "СОДЕРЖАНИЕ\\s+ДИССЕРТАЦИИ|ОСНОВНОЕ\\s+СОДЕРЖАНИЕ|ЗАКЛЮЧЕНИЕ|ОБЩИЕ\\s+ВЫВОДЫ|"
            + "СПИСОК\\s+(?:ЛИТЕРАТУРЫ|ПУБЛИКАЦИЙ|РАБОТ)|БИБЛИОГРАФИЧЕСКИЙ\\s+СПИСОК|ПРИЛОЖЕНИ[ЕЯ])");
    private static final Pattern PAGE_NUMBER = Pattern.compile("(?m)^\\h*\\d{1,4}\\h*$");

    public static List<Passage> extract(List<Page> pages) {
        var result = new ArrayList<Passage>();
        var spans = new ArrayList<Span>(); String active = null; int previous = 0;
        for (var page : pages) {
            if (!page.readable() || page.number() != previous + 1 && previous != 0) {
                finish(result, active, spans, true); active = null;
            }
            previous = page.number();
            if (!page.readable()) continue;
            String text = page.text(); int cursor = 0;
            var headings = HEADING.matcher(text);
            while (headings.find()) {
                if (active != null) add(spans, page, cursor, headings.start());
                finish(result, active, spans, false);
                active = field(headings.group("heading")); cursor = headings.start();
            }
            if (active != null) add(spans, page, cursor, text.length());
        }
        finish(result, active, spans, true);
        return List.copyOf(result);
    }
    private static void finish(List<Passage> result, String field, List<Span> spans, boolean incomplete) {
        if (field != null && !spans.isEmpty()) result.add(new Passage(field, spans, incomplete));
        spans.clear();
    }
    private static String field(String heading) {
        String s = heading.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
        if (s.startsWith("научная новизна")) return "novelty";
        if (s.startsWith("теоретическая")) return "theoreticalSignificance";
        if (s.startsWith("практическая")) return "practicalSignificance";
        if (s.startsWith("достоверность")) return "reliability";
        if (s.contains("личный вклад") || s.startsWith("личное участие") || s.startsWith("участие автора")) return "personalContribution";
        if (s.contains("положения")) return "propositions";
        return null;
    }
    private static void add(List<Span> spans, Page page, int from, int to) {
        String text = page.text();
        while (from < to && Character.isWhitespace(text.charAt(from))) from++;
        while (to > from && Character.isWhitespace(text.charAt(to - 1))) to--;
        var numbers = PAGE_NUMBER.matcher(text);
        while (numbers.find()) {
            if (numbers.start() == from) {
                from = numbers.end(); while (from < to && Character.isWhitespace(text.charAt(from))) from++;
            } else if (numbers.end() == to) {
                to = numbers.start(); while (to > from && Character.isWhitespace(text.charAt(to - 1))) to--;
            }
        }
        if (from < to) spans.add(new Span(page.number(), from, to));
    }
}
