package ru.mirea.dissertation.documents.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Compares defense identity. Evidence and differing source spellings are retained. */
public final class IdentityResolver {
    public static final String VERSION = "identity-3";
    public static final List<String> FIELDS = List.of("applicant", "title", "degree", "specialty", "workplace", "supervisor");
    private IdentityResolver() {}

    public record Candidate(String documentId, String kind, String field, int evidenceIndex,
                            String value, String normalized) {}
    public record Resolution(String status, String suggestedValue, List<Candidate> candidates) {
        public Resolution { candidates = List.copyOf(candidates); }
    }

    public static Map<String, Resolution> resolve(List<Candidate> sources) {
        var result = new LinkedHashMap<String, Resolution>();
        for (String field : FIELDS) {
            var candidates = sources.stream().filter(c -> c.field().equals(field))
                    .filter(c -> c.kind().equals("DISSERTATION") || c.kind().equals("ABSTRACT")
                            || field.equals("workplace") && c.kind().equals("ORGANIZATION_CONCLUSION"))
                    .map(c -> new Candidate(c.documentId(), c.kind(), field, c.evidenceIndex(), c.value(),
                            normalize(field, c.value()))).toList();
            var byDocument = new LinkedHashMap<String, List<String>>();
            candidates.forEach(c -> byDocument.computeIfAbsent(c.documentId(), ignored -> new ArrayList<>())
                    .add(c.normalized()));
            boolean ambiguous = byDocument.values().stream().anyMatch(v -> v.stream().distinct().count() > 1);
            var variants = candidates.stream().map(Candidate::normalized).distinct().toList();
            String status = candidates.isEmpty() ? "NOT_FOUND" : ambiguous ? "AMBIGUOUS"
                    : variants.size() > 1 ? "CONFLICT" : "REQUIRES_REVIEW";
            result.put(field, new Resolution(status, variants.size() == 1 ? candidates.getFirst().value() : "", candidates));
        }
        return java.util.Collections.unmodifiableMap(result);
    }

    public static String normalize(String field, String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC)
                .replace('\u00a0', ' ').replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
        return switch (field) {
            case "title" -> normalized.replaceFirst("^на тему\\s*[:：]?\\s*", "")
                    .replaceAll("^[«\"]|[»\"]$", "").strip();
            case "degree" -> normalized.replaceFirst("^кандидат[а-яё]*\\s+", "кандидат ")
                    .replaceFirst("^доктор[а-яё]*\\s+", "доктор ");
            case "specialty" -> {
                var matcher = Pattern.compile("\\b[1-5]\\.\\d{1,2}\\.\\d{1,2}\\b").matcher(normalized);
                yield matcher.find() ? matcher.group() : normalized;
            }
            default -> normalized;
        };
    }
}
