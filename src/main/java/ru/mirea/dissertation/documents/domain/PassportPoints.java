package ru.mirea.dissertation.documents.domain;

import java.util.*;
import java.util.regex.Pattern;

/** Only explicitly numbered research directions. Every span is an address in an unchanged page. */
public final class PassportPoints {
    private PassportPoints() {}
    public record Page(int number, String text, boolean readable) {}
    public record Span(int page, int start, int end) {}
    public record Point(String number, List<Span> spans, boolean partial) {
        public Point { spans = List.copyOf(spans); }
    }
    private static final Pattern START = Pattern.compile("(?iu)^\\h*Направления\\h+(?:научных\\h+)?исследований\\h*[:.]?\\h*$");
    private static final Pattern STOP = Pattern.compile("(?iuU)^\\h*(?:(?:Шифры?\\h+)?Смежны[ех]\\h+(?:научных\\h+)?специальност[ие]й?|Отрасл[ьи]\\h+наук|Область\\h+науки|Группа\\h+научных|Шифр\\h+специальности|Примечани[ея])\\b.*");
    private static final Pattern NUMBER = Pattern.compile("^\\h*(\\d{1,2}(?:\\.\\d{1,2})?)[.)]\\h+\\S.*$");

    public static List<Point> extract(List<Page> pages) {
        var result = new ArrayList<Point>(); var spans = new ArrayList<Span>();
        String number = null; boolean active = false, partial = false; int previous = 0;
        for (var page : pages) {
            if (!page.readable() || previous != 0 && page.number() != previous + 1) {
                if (number != null) result.add(new Point(number, spans, true));
                spans = new ArrayList<>(); number = null; active = false; partial = false;
            }
            previous = page.number();
            if (!page.readable()) continue;
            var lines = Pattern.compile("[^\\r\\n]+(?:\\r\\n|[\\r\\n]|$)").matcher(page.text());
            while (lines.find()) {
                String line = lines.group().stripTrailing();
                if (START.matcher(line).matches()) {
                    if (number != null) result.add(new Point(number, spans, true));
                    active = true; number = null; spans = new ArrayList<>(); partial = false; continue;
                }
                if (!active) continue;
                if (STOP.matcher(line).matches()) {
                    if (number != null) result.add(new Point(number, spans, partial));
                    active = false; number = null; spans = new ArrayList<>(); continue;
                }
                var match = NUMBER.matcher(line);
                if (match.matches()) {
                    if (number != null) result.add(new Point(number, spans, partial));
                    number = match.group(1); spans = new ArrayList<>(); partial = false;
                }
                if (number == null || line.isBlank() || line.strip().matches("\\d+")) continue;
                int start = lines.start(), end = start + line.length();
                while (start < end && Character.isWhitespace(page.text().charAt(start))) start++;
                if (!spans.isEmpty() && spans.getLast().page() == page.number()) {
                    var last = spans.removeLast(); spans.add(new Span(page.number(), last.start(), end));
                } else spans.add(new Span(page.number(), start, end));
            }
            if (result.size() > 200) throw new IllegalArgumentException("В паспорте слишком много пунктов; уточните диапазон страниц");
        }
        if (number != null) result.add(new Point(number, spans, partial));
        return List.copyOf(result);
    }
}
