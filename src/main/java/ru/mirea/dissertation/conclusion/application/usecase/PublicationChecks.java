package ru.mirea.dissertation.conclusion.application.usecase;

import java.util.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.domain.ProjectRules;
import ru.mirea.dissertation.conclusion.domain.PublicationRules;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;

final class PublicationChecks {
    private PublicationChecks() {}

    static void validate(Policy policy) {
        if (policy.publicationRules().size() > 50) throw new IllegalArgumentException("Допускается до 50 правил публикаций");
        var ids = new HashSet<String>();
        for (var rule : policy.publicationRules()) {
            if (rule == null || rule.id() == null || !rule.id().matches("[A-Za-z0-9_-]{1,80}") || !ids.add(rule.id()))
                throw new IllegalArgumentException("Укажите уникальные идентификаторы правил публикаций");
            ProjectRules.text(rule.label(), 300, "название правила");
            ProjectRules.text(rule.basis(), 4000, "основание правила публикаций");
            ProjectRules.text(rule.applicabilityReason(), 4000, "применимость правила");
            if (rule.label().isBlank() || !List.of("APPLIES", "NOT_APPLICABLE", "UNKNOWN").contains(rule.applicability()))
                throw new IllegalArgumentException("Укажите название и применимость правила публикаций");
            if (rule.minimum() != null && (rule.minimum() < 0 || rule.minimum() > 1000))
                throw new IllegalArgumentException("Минимум по правилу должен быть от 0 до 1000");
            if (rule.categories().size() > 50 || new HashSet<>(rule.categories()).size() != rule.categories().size()
                    || rule.categories().stream().anyMatch(c -> c == null || !c.matches("[A-Z][A-Z0-9_]{0,39}")))
                throw new IllegalArgumentException("Категории правила: уникальные коды из латинских заглавных букв, цифр и подчёркивания");
        }
    }

    static String version(Policy p) {
        var text = new StringBuilder();
        append(text, "publication-count-1", p.minimumPublications(), p.quorumNumerator(), p.quorumDenominator(),
                p.voteNumerator(), p.voteDenominator(), p.basis());
        if(p.registryVersion()!=null)append(text,"registry",p.registryVersion().id(),p.registryVersion().sha256());
        for (var r : p.publicationRules()) {
            append(text, r.id(), r.label(), r.minimum(), r.applicability(), r.applicabilityReason(), r.basis(), r.categories().size());
            r.categories().forEach(c -> append(text, c));
        }
        return "local-" + ProjectInputs.hash(text.toString()).substring(0, 16);
    }

    static List<Finding> inspect(Project project, Map<String, Fact> facts, DefenseExtractions.Snapshot snapshot) {
        var findings = new ArrayList<Finding>(); var inputs = new ArrayList<PublicationRules.Input>();
        var seen = new HashSet<String>(); var policy = project.policy();
        var hash = new StringBuilder();
        append(hash, "publication-count-1", project.defenseId(), project.version(), project.snapshotId(), project.cardRevision(),
                policy.version(), policy.confirmed(), policy.publicationListComplete());
        for (var pub : project.publications()) {
            var fact = facts.get(pub.sourceKey());
            boolean verified = pub.verified() && fact != null && fact.confirmed() && !fact.sources().isEmpty()
                    && fact.sources().stream().allMatch(s -> ProjectChecks.sourceExists(snapshot, s));
            inputs.add(new PublicationRules.Input(pub.id(), pub.citation(), pub.category(), verified));
            append(hash, pub.id(), pub.citation(), pub.category(), pub.sourceKey(), pub.verified(), verified,
                    fact == null ? null : fact.fingerprint(), fact == null ? null : fact.value());
            if (!seen.add(PublicationRules.normalized(pub.citation())))
                findings.add(new Finding("DUPLICATE_PUBLICATION", "BLOCK", "Повтор публикации: " + pub.citation(), List.of(pub.sourceKey()), policy.version()));
            if (!verified) findings.add(new Finding("PUBLICATION_REVIEW", "BLOCK", "Сверьте публикацию, категорию и подтверждённый источник с цитатой: " + pub.citation(), List.of(pub.sourceKey()), policy.version()));
        }
        var rules = policy.publicationRules().isEmpty()
                ? List.of(new PublicationRule("legacy-minimum", "Минимум учитываемых публикаций", List.of("QUALIFYING"),
                    policy.minimumPublications(), "APPLIES", policy.basis(), policy.basis())) : policy.publicationRules();
        String inputHash = ProjectInputs.hash(hash.toString());
        for (var r : rules) {
            var result = PublicationRules.evaluate(inputs, new HashSet<>(r.categories()), r.minimum(), r.applicability(),
                    !r.applicabilityReason().isBlank() && !r.basis().isBlank(), policy.confirmed() && !policy.basis().isBlank(), policy.publicationListComplete());
            String message = r.label() + ": подтверждено уникальных записей — " + result.countedIds().size()
                    + "; минимум — " + (r.minimum() == null ? "не задан" : r.minimum()) + ". " + switch (result.status()) {
                        case PASS -> "Подтверждённого количества достаточно.";
                        case FAIL -> "Полный проверенный список не достигает заданного минимума.";
                        case INSUFFICIENT_DATA -> "Проверьте полноту списка, записи, порог, основание и применимость правила.";
                        case NOT_APPLICABLE -> "Не применяется: " + r.applicabilityReason();
                    };
            var fields = project.publications().stream().map(Publication::sourceKey).distinct().toList();
            var calculation = new PublicationCalculation(r.id(), r.categories(), r.minimum(), result.countedIds().size(),
                    result.countedIds(), result.uncertainIds(), policy.publicationListComplete(), r.applicability(), r.applicabilityReason(), r.basis(), inputHash, project.publications());
            findings.add(new Finding(policy.publicationRules().isEmpty() ? "PUBLICATIONS" : "PUBLICATIONS_" + r.id(),
                    result.status().name(), message, fields, policy.version() + "/publication-count-1", calculation));
        }
        return List.copyOf(findings);
    }

    private static void append(StringBuilder text, Object... values) {
        for (var value : values) {
            if (value == null) text.append("-1:");
            else { String s = value.toString(); text.append(s.length()).append(':').append(s); }
        }
    }
}
