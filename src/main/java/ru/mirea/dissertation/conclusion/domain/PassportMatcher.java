package ru.mirea.dissertation.conclusion.domain;

import java.util.*;
import java.util.regex.Pattern;

/** A transparent lexical shortlist. It does not evaluate scientific or legal compliance. */
public final class PassportMatcher {
    private PassportMatcher() {}
    public static final String VERSION = "passport-terms-1";
    private static final Set<String> COMMON = Set.of("исследование", "исследования", "исследований", "научных", "научной", "научные",
            "методов", "методы", "метода", "разработка", "разработки", "использование", "использования", "результаты", "результатов",
            "основе", "основных", "новых", "данных", "также", "которые", "которых", "позволяет", "применение", "применения");
    private static final Pattern WORD = Pattern.compile("[\\p{L}]{5,}");
    public static Set<String> terms(String text) {
        var terms = new TreeSet<String>(); var matcher = WORD.matcher(text.toLowerCase(Locale.ROOT).replace('ё', 'е'));
        while (matcher.find()) if (!COMMON.contains(matcher.group())) terms.add(matcher.group());
        return Set.copyOf(terms);
    }
    public static List<String> sharedTerms(String statement, String point) {
        return sharedTerms(terms(statement), terms(point));
    }
    public static List<String> sharedTerms(Set<String> statement, Set<String> point) {
        var terms = new TreeSet<>(statement); terms.retainAll(point); return List.copyOf(terms);
    }
    public static List<String> statements(String text) {
        var markers = Pattern.compile("(?m)^\\h*\\d{1,2}[.)]\\h+(?=\\S)").matcher(text);
        var starts = new ArrayList<Integer>(); while (markers.find()) starts.add(markers.start());
        if (starts.isEmpty()) return text.isBlank() ? List.of() : List.of(StatementText.normalize(text));
        var result = new ArrayList<String>();
        for (int i = 0; i < starts.size(); i++) {
            String s = text.substring(starts.get(i), i + 1 == starts.size() ? text.length() : starts.get(i + 1));
            result.add(StatementText.normalize(s));
        }
        return List.copyOf(result);
    }
}
