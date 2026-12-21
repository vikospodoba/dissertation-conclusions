package ru.mirea.dissertation.conclusion.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;

/** Conservative text segmentation; it does not establish that a statement follows from its sources. */
public final class StatementText {
    private static final Pattern NUMBER = Pattern.compile("(?<![\\p{N}])\\d+(?:[.,:/−-]\\d+)*(?![\\p{N}])");
    private static final Set<String> ABBREVIATIONS = Set.of("рис", "табл", "стр", "проф", "акад", "пункт", "им", "др", "тел");
    private StatementText() {}
    public static List<String> split(String text) {
        var result = new ArrayList<String>();
        for (String paragraph : text.split("\\R+")) {
            int start = 0;
            for (int i = 0; i < paragraph.length() - 1; i++) {
                char end = paragraph.charAt(i);
                if (end != '.' && end != '!' && end != '?') continue;
                int next = i + 1;
                while (next < paragraph.length() && Character.isWhitespace(paragraph.charAt(next))) next++;
                if (next == i + 1 || next == paragraph.length() || !Character.isUpperCase(paragraph.charAt(next))) continue;
                int tokenStart = i;
                while (tokenStart > start && Character.isLetter(paragraph.charAt(tokenStart - 1))) tokenStart--;
                String token = paragraph.substring(tokenStart, i).toLowerCase(Locale.ROOT);
                // Keep initials, academic abbreviations and numbered list markers together.
                if (end == '.' && (token.length() < 3 || ABBREVIATIONS.contains(token))) continue;
                add(result, paragraph.substring(start, i + 1)); start = next; i = next - 1;
            }
            add(result, paragraph.substring(start));
        }
        return List.copyOf(result);
    }
    public static String normalize(String text) { return text.strip().replaceAll("\\s+", " "); }
    public static Set<String> numbers(String text) {
        var result = new LinkedHashSet<String>(); var matcher = NUMBER.matcher(text);
        while (matcher.find()) result.add(matcher.group());
        return Set.copyOf(result);
    }
    private static void add(List<String> result, String value) { if (!value.isBlank()) result.add(value.strip()); }
}
