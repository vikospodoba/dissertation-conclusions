package ru.mirea.dissertation.conclusion.application.usecase;

import java.util.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.domain.ProjectRules;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;

final class ProjectChecks {
    private ProjectChecks() {}
    static List<Finding> inspect(Project project, List<Fact> inputs, DefenseExtractions.Snapshot snapshot, int cardRevision) {
        var results = new ArrayList<Finding>();
        var facts = new HashMap<String, Fact>(); project.facts().forEach(f -> facts.put(f.key(), f));
        String rule = "working-field-map-1";
        if (project.cardRevision() != cardRevision || inputs.stream().anyMatch(f -> !facts.containsKey(f.key()) || !facts.get(f.key()).fingerprint().equals(f.fingerprint())))
            results.add(new Finding("STALE_INPUTS", "BLOCK", "Карточка изменилась. Обновите основания проекта; ручной текст сохранится, подтверждения изменённых данных снимутся.", List.of(), rule));
        for (String key : ProjectRules.REQUIRED_FACTS) {
            var f = facts.get(key);
            if (f == null || f.value().isBlank() || !f.confirmed()) results.add(new Finding("REQUIRED_FIELD", "BLOCK", "Заполните и подтвердите: " + (f == null ? key : f.label()), List.of(key), rule));
        }
        for (var f : project.facts()) {
            if (f.key().startsWith("retained.")) {
                results.add(new Finding("RETAINED_MANUAL", "REQUIRES_REVIEW", "Сохранено прежнее основание. При необходимости перенесите значение в актуальное поле: " + f.label(), List.of(f.key()), rule));
                continue;
            }
            if (f.key().startsWith("document.") && (f.key().endsWith(".reviewAuthor") || f.key().endsWith(".reviewDate") || f.key().endsWith(".assessment")) && (f.value().isBlank() || !f.confirmed()))
                results.add(new Finding("REVIEW_DETAILS", "BLOCK", "Проверьте сведения отдельного отзыва: " + f.label(), List.of(f.key()), rule));
            for (var source : f.sources()) {
                boolean exists = sourceExists(snapshot, source);
                if (!exists) results.add(new Finding("SOURCE_MISMATCH", "BLOCK", "Цитата не подтверждена текстом сохранённой страницы: " + f.label(), List.of(f.key()), rule));
            }
        }
        for (var section : project.sections()) {
            if (section.text().isBlank() || !section.confirmed()) results.add(new Finding("SECTION_REVIEW", "BLOCK", "Заполните и подтвердите раздел: " + section.title(), section.bases(), rule));
            if (section.bases().stream().anyMatch(key -> !facts.containsKey(key) || !facts.get(key).confirmed()))
                results.add(new Finding("SECTION_BASIS", "BLOCK", "Есть неподтверждённые основания раздела: " + section.title(), section.bases(), rule));
            if (!section.id().equals("evaluation") && section.bases().isEmpty())
                results.add(new Finding("NO_SECTION_BASIS", "BLOCK", "Привяжите раздел к проверенным полям карточки: " + section.title(), List.of(), rule));
            if (section.id().equals("evaluation")) continue;
            var location = List.of("section." + section.id());
            if (!section.text().isBlank() && section.claims().isEmpty())
                results.add(new Finding("NO_STATEMENTS", "BLOCK", "Разметьте утверждения и их основания: " + section.title(), location, ProjectStatements.RULE));
            if (!section.claims().isEmpty() && !ProjectStatements.covers(section))
                results.add(new Finding("SECTION_CLAIM_TEXT", "BLOCK", "Текст раздела не совпадает с размеченными утверждениями. Перенесите изменения в утверждения или разметьте текст заново: " + section.title(), location, ProjectStatements.RULE));
            for (int i = 0; i < section.claims().size(); i++) {
                var claim = section.claims().get(i); String prefix = section.title() + ", утверждение " + (i + 1) + ": ";
                if (claim.bases().isEmpty()) results.add(new Finding("CLAIM_WITHOUT_BASIS", "BLOCK", prefix + "добавьте подтверждающие поля", location, ProjectStatements.RULE));
                if (!claim.confirmed()) results.add(new Finding("CLAIM_REVIEW", "BLOCK", prefix + "проверьте смысл и основания", location, ProjectStatements.RULE));
                if (!ProjectStatements.current(claim, project.facts()) || !ProjectStatements.ready(claim.bases(), project.facts()))
                    results.add(new Finding("CLAIM_STALE_BASIS", "BLOCK", prefix + "основание изменилось или не подтверждено. Сверьте текст и подтвердите заново", location, ProjectStatements.RULE));
                if (claim.bases().stream().anyMatch(b -> !section.bases().contains(b.factKey())))
                    results.add(new Finding("CLAIM_SECTION_BASIS", "BLOCK", prefix + "основание утверждения отсутствует в списке оснований раздела", location, ProjectStatements.RULE));
                var numbers = ProjectStatements.unsupportedNumbers(claim.text(), claim.bases());
                if (!numbers.isEmpty()) results.add(new Finding("CLAIM_UNSUPPORTED_NUMBER", "BLOCK", prefix + "в основаниях не найдены числа: " + String.join(", ", numbers), location, ProjectStatements.RULE));
            }
        }
        if (!project.policy().confirmed() || project.policy().basis().isBlank())
            results.add(new Finding("RULES_UNCONFIRMED", "BLOCK", "Укажите основание и подтвердите рабочие правила. Они не заменяют утверждённый заказчиком реестр.", List.of(), project.policy().version()));
        results.addAll(PublicationChecks.inspect(project, facts, snapshot));
        results.addAll(SpecialtyMappings.inspect(project, facts, snapshot));
        for (var doc : snapshot.card().documents()) if (!doc.status().equals("READ")) results.add(new Finding("DOCUMENT_QUALITY", "BLOCK", "Файл прочитан не полностью: " + doc.filename() + ". Замените файл или добавьте проверенный результат распознавания.", List.of(), rule));
        if (results.isEmpty()) results.add(new Finding("READY", "PASS", "Рабочие проверки пройдены", List.of(), rule));
        return List.copyOf(results);
    }
    static boolean blocked(List<Finding> findings) { return findings.stream().anyMatch(f -> List.of("BLOCK", "FAIL", "INSUFFICIENT_DATA").contains(f.status())); }
    static boolean sourceExists(DefenseExtractions.Snapshot snapshot, Source source) {
        return snapshot.id().equals(source.snapshotId()) && !source.quote().isBlank() && snapshot.card().documents().stream()
                .filter(d -> d.id().equals(source.documentId()) && d.sha256().equals(source.sha256()))
                .flatMap(d -> d.pages().stream()).anyMatch(p -> p.number() == source.page() && p.text() != null && p.text().contains(source.quote()));
    }
}
