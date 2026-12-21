package ru.mirea.dissertation.conclusion.application.usecase;

import java.util.*;
import java.util.regex.Pattern;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.domain.PassportMatcher;
import ru.mirea.dissertation.conclusion.domain.StatementText;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;

final class SpecialtyMappings {
    private SpecialtyMappings() {}
    static final String RULE = "specialty-mapping-2";
    private static final Pattern CODE = Pattern.compile("(?<![\\d.])([1-5]\\.\\d{1,2}\\.\\d{1,2})(?!\\d)");
    private static String code(String value) {
        var m = CODE.matcher(value); var found = new HashSet<String>();
        while (m.find()) found.add(m.group(1));
        return found.size() == 1 ? found.iterator().next() : "";
    }
    private static boolean current(Mapping m, Map<String, Fact> facts) {
        var a = facts.get(m.sourceKey()); var b = facts.get(m.passportSourceKey());
        return a != null && b != null && a.fingerprint().equals(m.sourceFingerprint()) && a.value().equals(m.sourceValue())
                && b.fingerprint().equals(m.passportFingerprint()) && b.value().equals(m.passportPoint());
    }
    static List<Mapping> invalidate(List<Mapping> mappings, List<Fact> inputs) {
        var facts = new HashMap<String, Fact>(); inputs.forEach(f -> facts.put(f.key(), f));
        return mappings.stream().map(m -> new Mapping(m.statement(), m.sourceKey(), m.passportPoint(), m.passportSourceKey(),
                m.sourceValue(), m.sourceFingerprint(), m.passportFingerprint(), m.confirmed() && current(m, facts)
                && facts.get(m.sourceKey()).confirmed() && facts.get(m.passportSourceKey()).confirmed())).toList();
    }
    private static boolean traced(Fact fact, DefenseExtractions.Snapshot snapshot) {
        return fact != null && !fact.sources().isEmpty() && fact.sources().stream().allMatch(s -> ProjectChecks.sourceExists(snapshot, s));
    }
    private static boolean proposition(Fact fact, DefenseExtractions.Snapshot snapshot) {
        return fact != null && fact.key().matches("document\\.[^.]+\\.propositions") && fact.sources().stream().allMatch(s -> snapshot.card().documents().stream()
                .anyMatch(d -> d.id().equals(s.documentId()) && List.of("ABSTRACT", "DISSERTATION").contains(d.kind())));
    }
    private static boolean passportPoint(Fact fact, DefenseExtractions.Snapshot snapshot) {
        return fact != null && fact.key().matches("document\\.[^.]+\\.passportPoint\\..+") && fact.sources().stream().allMatch(s -> snapshot.card().documents().stream()
                .anyMatch(d -> d.id().equals(s.documentId()) && d.kind().equals("SPECIALTY_PASSPORT")));
    }
    private static boolean sameSpecialty(Fact point, Map<String, Fact> facts) {
        var identity = facts.get("identity.specialty");
        if (identity == null || code(identity.value()).isBlank() || point == null || !point.key().contains(".passportPoint.")) return false;
        String prefix = point.key().substring(0, point.key().indexOf(".passportPoint."));
        var specialty = facts.get(prefix + ".passportSpecialty");
        return specialty != null && code(identity.value()).equals(code(specialty.value()));
    }
    static List<Finding> inspect(Project project, Map<String, Fact> facts, DefenseExtractions.Snapshot snapshot) {
        if (project.specialtyMappings().isEmpty()) return List.of(new Finding("SPECIALTY_MAPPING", "INSUFFICIENT_DATA",
                "Не составлена таблица сопоставления положений и пунктов паспорта специальности", List.of(), RULE));
        var result = new ArrayList<Finding>(); var allKeys = new LinkedHashSet<String>();
        for (var m : project.specialtyMappings()) {
            var a = facts.get(m.sourceKey()); var b = facts.get(m.passportSourceKey());
            var keys = new ArrayList<>(List.of("identity.specialty", m.sourceKey(), m.passportSourceKey()));
            if (b != null && b.key().contains(".passportPoint.")) keys.add(b.key().substring(0, b.key().indexOf(".passportPoint.")) + ".passportSpecialty");
            allKeys.addAll(keys);
            if (!proposition(a, snapshot) || !passportPoint(b, snapshot) || !traced(a, snapshot) || !traced(b, snapshot))
                result.add(new Finding("SPECIALTY_MAPPING_SOURCE", "BLOCK", "Свяжите положение с цитатой из работы и пунктом загруженного паспорта", keys, RULE));
            else if (!current(m, facts) || !a.confirmed() || !b.confirmed() || !m.confirmed())
                result.add(new Finding("SPECIALTY_MAPPING_REVIEW", "BLOCK", "Сверьте оба источника и подтвердите предложенную связь; изменённые основания требуют повторной проверки", keys, RULE));
            if (a != null && (m.statement().isBlank() || !StatementText.normalize(a.value()).contains(StatementText.normalize(m.statement()))))
                result.add(new Finding("SPECIALTY_STATEMENT_QUOTE", "BLOCK", "Текст положения должен быть выдержкой из выбранного поля-источника", keys, RULE));
            if (!sameSpecialty(b, facts)) result.add(new Finding("SPECIALTY_PASSPORT_CODE", "BLOCK",
                    "Шифр специальности паспорта отсутствует или отличается от карточки защиты", keys, RULE));
            else {
                String key = b.key().substring(0, b.key().indexOf(".passportPoint.")) + ".passportSpecialty";
                if (!facts.get(key).confirmed() || !traced(facts.get(key), snapshot)) result.add(new Finding("PASSPORT_SPECIALTY_REVIEW", "BLOCK",
                        "Сверьте шифр специальности в загруженном паспорте", List.of("identity.specialty", key), RULE));
            }
        }
        if (result.isEmpty()) result.add(new Finding("SPECIALTY_MAPPING_READY", "PASS",
                "Источники и связи в таблице проверены человеком. Вывод о соответствии специальности формулирует совет.",
                List.copyOf(allKeys), RULE));
        return List.copyOf(result);
    }
    static MappingSuggestions suggest(Project p, DefenseExtractions.Snapshot snapshot, String documentId) {
        var facts = new HashMap<String, Fact>(); p.facts().forEach(f -> facts.put(f.key(), f));
        var passports = snapshot.card().documents().stream().filter(d -> d.kind().equals("SPECIALTY_PASSPORT")).toList();
        String selected = documentId == null || documentId.isBlank() ? passports.size() == 1 ? passports.getFirst().id() : "" : documentId;
        var points = p.facts().stream().filter(f -> f.key().startsWith("document." + selected + ".passportPoint.") && passportPoint(f, snapshot) && traced(f, snapshot)).toList();
        var statements = p.facts().stream().filter(f -> proposition(f, snapshot) && traced(f, snapshot)).toList();
        var findings = new ArrayList<Finding>(); var suggestions = new ArrayList<MappingSuggestion>(); var unmatched = new ArrayList<String>();
        var unmatchedStatements = new ArrayList<UnmatchedStatement>();
        var pointTerms = new HashMap<String, Set<String>>(); points.forEach(f -> pointTerms.put(f.key(), PassportMatcher.terms(f.value())));
        if (points.isEmpty()) findings.add(new Finding("PASSPORT_POINTS_MISSING", "INSUFFICIENT_DATA", "Загрузите и выберите паспорт с пронумерованными направлениями исследований", List.of(), RULE));
        else if (points.stream().noneMatch(f -> sameSpecialty(f, facts))) findings.add(new Finding("SPECIALTY_PASSPORT_CODE", "INSUFFICIENT_DATA", "Шифр выбранного паспорта не совпадает с карточкой или не прочитан", List.of("identity.specialty", "document." + selected + ".passportSpecialty"), RULE));
        if (statements.isEmpty()) findings.add(new Finding("PROPOSITIONS_MISSING", "INSUFFICIENT_DATA", "В автореферате или диссертации не найдены положения на защиту с цитатами", List.of(), RULE));
        int examined = 0;
        for (var a : statements) {
            boolean matched = false;
            String quoted = String.join("\n", a.sources().stream().map(Source::quote).toList());
            String input = StatementText.normalize(quoted).equals(StatementText.normalize(a.value())) ? quoted : a.value();
            for (String statement : PassportMatcher.statements(input)) {
                if (++examined > 100) break;
                if (statement.length() > 10000) {
                    findings.add(new Finding("PROPOSITION_BOUNDARY", "REQUIRES_REVIEW", "Длинный фрагмент положений нужно разделить вручную", List.of(a.key()), RULE));
                    continue;
                }
                var candidates = new ArrayList<MappingSuggestion>();
                var terms = PassportMatcher.terms(statement);
                for (var b : points) if (sameSpecialty(b, facts)) {
                    var shared = PassportMatcher.sharedTerms(terms, pointTerms.get(b.key()));
                    if (shared.size() < 2) continue;
                    var mapping = new Mapping(statement, a.key(), b.value(), b.key(), a.value(), a.fingerprint(), b.fingerprint(), false);
                    candidates.add(new MappingSuggestion(mapping, shared, a.sources(), b.sources()));
                }
                candidates.sort(Comparator.comparingInt((MappingSuggestion s) -> s.sharedTerms().size()).reversed().thenComparing(s -> s.mapping().passportSourceKey()));
                if (!candidates.isEmpty()) { suggestions.addAll(candidates.stream().limit(3).toList()); matched = true; }
                else {
                    unmatchedStatements.add(new UnmatchedStatement(statement, a.key(), a.sources()));
                    if (!unmatched.contains(a.key())) unmatched.add(a.key());
                }
            }
            if (!matched && !unmatched.contains(a.key())) unmatched.add(a.key());
        }
        if (examined > 100) findings.add(new Finding("PROPOSITION_LIMIT", "REQUIRES_REVIEW", "Подбор выполнен для первых 100 фрагментов; остальные сопоставьте вручную", List.of(), RULE));
        if (suggestions.size() > 300) {
            suggestions.subList(300, suggestions.size()).clear();
            findings.add(new Finding("MAPPING_SUGGESTION_LIMIT", "REQUIRES_REVIEW", "Показаны первые 300 предложений. Для остальных положений заполните связи вручную", List.of(), RULE));
        }
        findings.add(new Finding("LEXICAL_SHORTLIST", "REQUIRES_REVIEW", "Подбор основан на совпадении терминов. Он не устанавливает смысловую связь или соответствие специальности; каждую связь проверяет человек", List.of(), PassportMatcher.VERSION));
        return new MappingSuggestions(p.defenseId(), p.version(), p.snapshotId(), PassportMatcher.VERSION, selected, suggestions, unmatched, findings, unmatchedStatements);
    }
}
