package ru.mirea.dissertation.documents.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Document requisites only, excluding dates and numbers of quoted legal acts. */
public final class DecisionHeader {
    private DecisionHeader() {}
    public record Span(int start, int end) {}
    private static final Pattern TITLE = Pattern.compile("(?imuU)^\\h*(?:ВЫПИСКА|ПРОТОКОЛ|РЕШЕНИЕ)\\b");
    private static final Pattern BODY = Pattern.compile("(?imuU)^\\h*(?:Присутствовали|Слушали|Постановили|Решили|Повестка|Была\\s+создана|В\\s+соответствии)\\b");

    public static List<Span> extract(String text, String field) {
        var title = TITLE.matcher(text);
        if (!title.find() || title.start() > 800) return List.of();
        int from = title.start(), to = Math.min(text.length(), title.end() + 600);
        var body = BODY.matcher(text).region(title.end(), to);
        if (body.find()) to = body.start();
        String regex = switch (field) {
            case "decisionDate" -> "(?iuU)(?:\\b\\d{1,2}\\.\\d{1,2}\\.20\\d{2}\\b|[«\"]?\\b\\d{1,2}[»\"]?\\s+(?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря)\\s+20\\d{2}\\b)";
            case "decisionNumber" -> "(?iuU)(?:№|протокол(?:а)?)\\h*[0-9]+(?:[/–-][0-9]+)*";
            default -> throw new IllegalArgumentException("Unknown decision requisite");
        };
        var matches = Pattern.compile(regex).matcher(text).region(from, to);
        var spans = new ArrayList<Span>();
        while (matches.find()) spans.add(new Span(matches.start(), matches.end()));
        // Ambiguous headers require manual input rather than selecting the first candidate.
        return spans.size() == 1 ? List.copyOf(spans) : List.of();
    }
}
