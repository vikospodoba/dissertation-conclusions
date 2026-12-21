package ru.mirea.dissertation.conclusion.application.usecase;

import java.time.Instant;
import java.util.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.domain.ProjectRules;
import ru.mirea.dissertation.conclusion.domain.StatementText;

/** Evidence snapshots are constructed on the server, never accepted from the browser. */
final class ProjectStatements {
    static final String RULE = "statement-evidence-1";
    private ProjectStatements() {}

    static List<Claim> save(Section prior, SectionEdit edit, List<Fact> facts, String actor, Instant now) {
        if (prior.id().equals("evaluation")) {
            if (edit.claims() != null && !edit.claims().isEmpty()) throw new IllegalArgumentException("Вывод совета вносится человеком без автоматической разметки утверждений");
            return List.of();
        }
        var changes = edit.claims();
        if (changes == null) {
            if (prior.text().equals(edit.text()) && prior.bases().equals(edit.bases()) && !prior.claims().isEmpty())
                changes = prior.claims().stream().map(c -> new ClaimEdit(c.id(), c.text(), c.confirmed(), c.bases().stream().map(ClaimBasis::factKey).toList())).toList();
            else changes = StatementText.split(edit.text()).stream().map(text -> new ClaimEdit(UUID.randomUUID().toString(), text, edit.confirmed(), edit.bases())).toList();
        }
        if (changes.size() > 500) throw new IllegalArgumentException("В разделе допускается до 500 утверждений");
        var seen = new HashSet<String>(); var result = new ArrayList<Claim>();
        for (var change : changes) {
            if (change == null || change.id() == null || !change.id().matches("[A-Za-z0-9_-]{1,100}") || !seen.add(change.id())
                    || change.bases() == null || change.bases().size() > 100 || change.bases().stream().distinct().count() != change.bases().size())
                throw new IllegalArgumentException("Проверьте идентификаторы и основания утверждений");
            ProjectRules.text(change.text(), 200000, "утверждение");
            if (change.text().isBlank()) throw new IllegalArgumentException("Пустое утверждение следует удалить");
            var old = prior.claims().stream().filter(c -> c.id().equals(change.id())).findFirst().orElse(null);
            var bases = bind(change.bases(), facts).stream().map(b -> old == null ? b : old.bases().stream()
                    .filter(priorBasis -> priorBasis.factKey().equals(b.factKey()) && priorBasis.fingerprint().equals(b.fingerprint()) && priorBasis.value().equals(b.value())
                            && priorBasis.sources().stream().allMatch(s -> sourceCovered(s, b.sources()))).findFirst().orElse(b)).toList();
            boolean unchanged = old != null && old.text().equals(change.text()) && old.bases().equals(bases);
            boolean confirmed = change.confirmed() && ready(bases, facts) && (old == null || !old.confirmed() || unchanged);
            if (!unsupportedNumbers(change.text(), bases).isEmpty()) confirmed = false;
            result.add(new Claim(change.id(), change.text(), unchanged ? old.origin() : "MANUAL", confirmed, bases,
                    unchanged && old.confirmed() == confirmed ? old.actor() : actor,
                    unchanged && old.confirmed() == confirmed ? old.savedAt() : now,
                    unchanged ? old.generatorVersion() : "manual-1"));
        }
        return List.copyOf(result);
    }
    static Section prepare(Section section, List<Fact> facts, String actor, Instant now) {
        if (List.of("evaluation", "identity").contains(section.id())) throw new IllegalArgumentException("Выберите текстовый раздел; реквизиты и вывод совета заполняются отдельно");
        var byText = new LinkedHashMap<String, Claim>();
        for (String key : section.bases()) {
            var fact = facts.stream().filter(f -> f.key().equals(key)).findFirst().orElse(null);
            if (fact == null || !fact.confirmed() || fact.value().isBlank() || key.startsWith("retained.")) continue;
            for (String text : StatementText.split(fact.value())) {
                var sources = fact.sources().stream().filter(s -> StatementText.normalize(s.quote()).contains(StatementText.normalize(text))).toList();
                if (sources.isEmpty()) continue;
                String normalized = StatementText.normalize(text);
                var existing = byText.get(normalized);
                var bases = new ArrayList<>(existing == null ? List.<ClaimBasis>of() : existing.bases());
                var basis = new ClaimBasis(key, fact.fingerprint(), fact.value(), sources);
                if (!bases.contains(basis)) bases.add(basis);
                byText.put(normalized, new Claim(existing == null ? UUID.randomUUID().toString() : existing.id(), text, "SOURCE_EXTRACT", false, bases, actor, now, "source-extract-1"));
            }
        }
        if (byText.isEmpty()) throw new IllegalStateException("Нет подтверждённых фрагментов для сборки. Подтвердите поля-основания с цитатами в источниках. Ручное значение без буквального фрагмента не включается автоматически.");
        if (byText.size() > 500) throw new IllegalArgumentException("Слишком много фрагментов: сократите список оснований раздела");
        var claims = List.copyOf(byText.values());
        var keys = claims.stream().flatMap(c -> c.bases().stream()).map(ClaimBasis::factKey).distinct().toList();
        return new Section(section.id(), section.title(), join(claims), false, false, keys, claims);
    }
    static List<Claim> invalidate(List<Claim> claims, List<Fact> facts) {
        return claims.stream().map(c -> current(c, facts) && ready(c.bases(), facts) ? c
                : new Claim(c.id(), c.text(), c.origin(), false, c.bases(), c.actor(), c.savedAt(), c.generatorVersion())).toList();
    }
    static boolean current(Claim claim, List<Fact> facts) {
        return claim.bases().stream().allMatch(b -> facts.stream().anyMatch(f -> f.key().equals(b.factKey()) && f.fingerprint().equals(b.fingerprint()) && f.value().equals(b.value())
                && b.sources().stream().allMatch(s -> sourceCovered(s, f.sources()))));
    }
    static boolean ready(List<ClaimBasis> bases, List<Fact> facts) {
        return !bases.isEmpty() && bases.stream().allMatch(b -> facts.stream().anyMatch(f -> f.key().equals(b.factKey()) && f.confirmed() && !f.value().isBlank() && !f.key().startsWith("retained.")));
    }
    static Set<String> unsupportedNumbers(String text, List<ClaimBasis> bases) {
        var allowed = new HashSet<String>();
        for (var basis : bases) { allowed.addAll(StatementText.numbers(basis.value())); basis.sources().forEach(s -> allowed.addAll(StatementText.numbers(s.quote()))); }
        var unknown = new TreeSet<>(StatementText.numbers(text)); unknown.removeAll(allowed); return Collections.unmodifiableSet(unknown);
    }
    static String join(List<Claim> claims) { return String.join("\n\n", claims.stream().map(Claim::text).toList()); }
    private static boolean sourceCovered(Source excerpt, List<Source> sources) {
        return sources.stream().anyMatch(s -> s.snapshotId().equals(excerpt.snapshotId()) && s.documentId().equals(excerpt.documentId())
                && s.sha256().equals(excerpt.sha256()) && s.page() == excerpt.page() && s.method().equals(excerpt.method()) && s.quote().contains(excerpt.quote()));
    }
    static boolean covers(Section s) { return StatementText.normalize(s.text()).equals(StatementText.normalize(join(s.claims()))); }
    private static List<ClaimBasis> bind(List<String> keys, List<Fact> facts) {
        return keys.stream().map(key -> {
            var fact = facts.stream().filter(f -> f.key().equals(key)).findFirst().orElseThrow(() -> new IllegalArgumentException("Неизвестное основание утверждения: " + key));
            return new ClaimBasis(key, fact.fingerprint(), fact.value(), fact.sources());
        }).toList();
    }
}
