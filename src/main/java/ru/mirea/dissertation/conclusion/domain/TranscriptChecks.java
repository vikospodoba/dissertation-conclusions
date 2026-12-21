package ru.mirea.dissertation.conclusion.domain;

import java.util.*;
import java.util.regex.Pattern;

/** Conservative comparisons: missing wording is never a proven semantic contradiction. */
public final class TranscriptChecks {
    private TranscriptChecks() {}
    public record Fragment(int start, int end, String quote) {}
    public record Result(String key, String label, String recordedValue, String status, String message, List<Fragment> fragments) {
        public Result { fragments = List.copyOf(fragments); }
    }
    public static List<Result> compare(String text, String remarks, String responses, Integer present,
                                       Integer forVotes, Integer againstVotes, Integer invalidVotes) {
        var result = new ArrayList<Result>();
        var normalized = normalize(text);
        notes(result, text, normalized, "meeting.remarks", "Замечание", remarks);
        notes(result, text, normalized, "meeting.responses", "Ответ соискателя", responses);
        number(result, text, "meeting.present", "Присутствовали", present,
                "присутств(?:овал[ои]?|ует|уют)\\s*[:—–-]?\\s*(\\d{1,4})(?!\\d)");
        number(result, text, "meeting.forVotes", "Тайное голосование: за", forVotes,
                "(?<![\\p{L}\\p{N}])[«\"“]?за[»\"”]?\\s*(?:проголосовал[ои]?\\s*|[:—–=-]\\s*)?(\\d{1,4})(?!\\d)");
        number(result, text, "meeting.againstVotes", "Тайное голосование: против", againstVotes,
                "(?<![\\p{L}\\p{N}])[«\"“]?против[»\"”]?\\s*(?:проголосовал[ои]?\\s*|[:—–=-]\\s*)?(\\d{1,4})(?!\\d)");
        number(result, text, "meeting.invalidVotes", "Недействительные бюллетени", invalidVotes,
                "недействительн(?:ых|ые|ый|ое|ая)\\s*(?:бюллетен(?:ей|я|и|ь)\\s*)?[:—–=-]?\\s*(\\d{1,4})(?!\\d)");
        return List.copyOf(result);
    }
    private static void notes(List<Result> result, String original, Normalized normalized, String key, String label, String notes) {
        var statements = StatementText.split(notes == null ? "" : notes);
        if (statements.isEmpty()) {
            result.add(new Result(key, label, "", "INSUFFICIENT_DATA", "Записи заседания не введены; сравнивать нечего", List.of()));
            return;
        }
        int index = 0;
        for (String statement : statements.stream().limit(200).toList()) {
            String needle = normalize(statement).text(); int match = normalized.text().indexOf(needle);
            var fragments = new ArrayList<Fragment>();
            if (match >= 0 && !needle.isBlank()) {
                int start = normalized.positions()[match], end = normalized.positions()[match + needle.length() - 1] + 1;
                fragments.add(fragment(original, start, end));
            }
            boolean found = !fragments.isEmpty();
            result.add(new Result(key + "." + (++index), label + " " + index, statement, found ? "FOUND" : "REQUIRES_REVIEW",
                    found ? "Найдено буквальное совпадение с учётом регистра, пробелов и е/ё; контекст проверяет секретарь"
                            : "Буквального совпадения нет. Возможен пересказ: это не доказанное расхождение по смыслу", fragments));
        }
        if (statements.size() > 200) result.add(new Result(key, label, "", "REQUIRES_REVIEW", "Свыше 200 записей: оставшиеся записи требуют отдельной сверки", List.of()));
    }
    private static void number(List<Result> result, String text, String key, String label, Integer expected, String expression) {
        if (expected == null) {
            result.add(new Result(key, label, "", "INSUFFICIENT_DATA", "Значение не внесено в принятую редакцию", List.of())); return;
        }
        var matcher = Pattern.compile(expression, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(text);
        var values = new LinkedHashSet<Integer>(); var fragments = new ArrayList<Fragment>();
        while (matcher.find() && fragments.size() < 20) {
            values.add(Integer.parseInt(matcher.group(1)));
            int start = Math.max(0, matcher.start() - 60), end = Math.min(text.length(), matcher.end() + 60);
            fragments.add(fragment(text, start, end));
        }
        String status, message;
        if (fragments.size() == 20 || values.size() > 1) {
            status = "REQUIRES_REVIEW"; message = "Есть несколько контекстов или значений " + values + "; выберите фрагмент тайного голосования вручную";
        } else if (values.isEmpty()) {
            status = "INSUFFICIENT_DATA"; message = "Явная подпись с числом не найдена. Числа словами и иной порядок фразы проверяются вручную";
        } else if (values.contains(expected)) {
            status = "FOUND"; message = "Подписанное число совпадает с записью заседания; проверьте контекст голосования";
        } else {
            status = "CONFLICT"; message = "В принятой редакции " + expected + ", в подписанном фрагменте " + values.iterator().next() + "; требуется проверка контекста";
        }
        result.add(new Result(key, label, expected.toString(), status, message, fragments));
    }
    private static Fragment fragment(String text, int start, int end) {
        // Locators stay in UTF-16 units, but excerpts must contain whole Unicode characters.
        if (start > 0 && Character.isLowSurrogate(text.charAt(start)) && Character.isHighSurrogate(text.charAt(start - 1))) start--;
        if (end < text.length() && end > 0 && Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) end++;
        return new Fragment(start, end, text.substring(start, end));
    }
    private record Normalized(String text, int[] positions) {}
    private static Normalized normalize(String text) {
        var value = new StringBuilder(); int[] positions = new int[text.length()];
        for (int i = 0; i < text.length(); i++) {
            char c = Character.toLowerCase(text.charAt(i)); if (c == 'ё') c = 'е';
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                if (value.isEmpty() || value.charAt(value.length() - 1) == ' ') continue;
                c = ' ';
            }
            positions[value.length()] = i; value.append(c);
        }
        if (!value.isEmpty() && value.charAt(value.length() - 1) == ' ') value.setLength(value.length() - 1);
        return new Normalized(value.toString(), positions);
    }
}
