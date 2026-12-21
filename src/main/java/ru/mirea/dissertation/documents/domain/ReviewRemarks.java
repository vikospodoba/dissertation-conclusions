package ru.mirea.dissertation.documents.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Numbered remarks with page-local offsets. Unreadable pages never join two fragments. */
public final class ReviewRemarks {
    private ReviewRemarks() {}
    public record Span(int start, int end) {}
    public record Page(int number, String text, boolean readable) {}
    public record Segment(int page, int start, int end) {}
    public record Item(int number, List<Segment> sources, boolean incomplete) {
        public Item { sources = List.copyOf(sources); }
    }
    private enum Kind { HEADING, NUMBER, CLOSING }
    private record Marker(int start, int end, Kind kind, int number) {}
    private static final Pattern HEADING = Pattern.compile(
            "(?imu)(?:замечани[яй][^\\r\\n:]{0,160}:|^\\h*Замечания(?:\\h+(?:по|к)\\h+[^\\r\\n:]{1,120})?\\h*$)");
    private static final Pattern NUMBER = Pattern.compile("(?m)^\\h*(\\d{1,2})(?:[.)]\\h*(?=[\\p{L}«\"(—-])|\\h+(?=[А-ЯЁA-Z]))");
    private static final Pattern CLOSING = Pattern.compile(
            "(?imU)^\\h*(?:(?:Выявленные|Указанные|Отмеченные|Перечисленные|Сделанные|Отмечу)\\b[^\\r\\n]{0,100}(?:замечани[яе]|недостатки)\\b|В целом\\b|Заключение\\b|Считаю,? что\\b|Несмотря на (?:указанные|отмеченные|выявленные)\\b)");

    public static List<Span> numbered(String text) {
        return extract(List.of(new Page(1, text, true))).stream().flatMap(item -> item.sources().stream())
                .map(source -> new Span(source.start(), source.end())).toList();
    }

    public static List<Item> extract(List<Page> pages) {
        var result = new ArrayList<Item>();
        var sources = new ArrayList<Segment>();
        boolean active = false;
        boolean incomplete = false;
        int number = 0;
        int previousPage = 0;
        for (var page : pages) {
            if (!page.readable() || (previousPage != 0 && page.number() != previousPage + 1)) {
                finish(result, sources, number, true);
                sources.clear(); number = 0; active = false;
            }
            previousPage = page.number();
            if (!page.readable()) continue;
            var markers = markers(page.text());
            int position = 0;
            for (var marker : markers) {
                if (marker.start() < position) continue;
                if (active && number != 0) append(sources, page, position, marker.start());
                switch (marker.kind()) {
                    case HEADING -> {
                        if (number != 0) finish(result, sources, number, true);
                        sources.clear(); number = 0; incomplete = false;
                        active = true; position = marker.end();
                    }
                    case CLOSING -> {
                        if (active) finish(result, sources, number, incomplete);
                        sources.clear(); number = 0; active = false; incomplete = false;
                        position = marker.end();
                    }
                    case NUMBER -> {
                        if (!active) { position = marker.end(); continue; }
                        if (number != 0 && marker.number() != number + 1) {
                            finish(result, sources, number, true);
                            sources.clear(); number = marker.number(); incomplete = true;
                            position = marker.start(); continue;
                        }
                        finish(result, sources, number, incomplete);
                        incomplete = number == 0 && marker.number() != 1;
                        sources.clear(); number = marker.number(); position = marker.start();
                    }
                }
            }
            if (active && number != 0) append(sources, page, position, page.text().length());
        }
        finish(result, sources, number, true);
        return List.copyOf(result);
    }

    private static List<Marker> markers(String text) {
        var result = new ArrayList<Marker>();
        var headings = HEADING.matcher(text);
        while (headings.find()) result.add(new Marker(headings.start(), headings.end(), Kind.HEADING, 0));
        var closing = CLOSING.matcher(text);
        while (closing.find()) result.add(new Marker(closing.start(), closing.end(), Kind.CLOSING, 0));
        var numbers = NUMBER.matcher(text);
        while (numbers.find()) result.add(new Marker(numbers.start(), numbers.end(), Kind.NUMBER, Integer.parseInt(numbers.group(1))));
        result.sort(java.util.Comparator.comparingInt(Marker::start));
        return result;
    }

    private static void append(List<Segment> sources, Page page, int start, int end) {
        while (start < end && Character.isWhitespace(page.text().charAt(start))) start++;
        while (end > start && Character.isWhitespace(page.text().charAt(end - 1))) end--;
        if (start < end) sources.add(new Segment(page.number(), start, end));
    }

    private static void finish(List<Item> result, List<Segment> sources, int number, boolean incomplete) {
        if (number != 0 && !sources.isEmpty()) result.add(new Item(number, sources, incomplete));
    }
}
