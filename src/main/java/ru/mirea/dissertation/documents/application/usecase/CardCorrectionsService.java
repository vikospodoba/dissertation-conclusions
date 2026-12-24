package ru.mirea.dissertation.documents.application.usecase;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.documents.application.api.CardCorrectionConflict;
import ru.mirea.dissertation.documents.application.api.CardCorrections;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.CardReviewRepository;
import ru.mirea.dissertation.documents.domain.CardReview;

@Service
class CardCorrectionsService implements CardCorrections {
    private final DefenseExtractions extractions;
    private final CardReviewRepository reviews;

    CardCorrectionsService(DefenseExtractions extractions, CardReviewRepository reviews) {
        this.extractions = extractions;
        this.reviews = reviews;
    }

    @Override public Result find(UUID defenseId, UUID snapshotId) {
        var fields = originalValues(snapshot(defenseId, snapshotId).card());
        return result(defenseId, snapshotId, fields, reviews.find(defenseId, snapshotId).orElseGet(CardReview::empty));
    }

    @Override public Result save(UUID defenseId, UUID snapshotId, int expectedRevision, List<Change> changes, String comment, String actor) {
        var fields = originalValues(snapshot(defenseId, snapshotId).card());
        if (changes == null) throw new IllegalArgumentException("Укажите изменения");
        var commands = changes.stream().map(change -> {
            if (change == null) throw new IllegalArgumentException("Пустое изменение");
            if (!"SET".equals(change.operation()) && !"RESET".equals(change.operation()))
                throw new IllegalArgumentException("Действие должно быть SET или RESET");
            return new CardReview.Change(change.fieldKey(), CardReview.Operation.valueOf(change.operation()), change.value());
        }).toList();
        try {
            var review = reviews.save(defenseId, snapshotId, expectedRevision, fields.keySet(), commands,
                    comment, Instant.now().truncatedTo(ChronoUnit.MICROS), actor);
            return result(defenseId, snapshotId, fields, review);
        } catch (CardReview.Conflict e) { throw new CardCorrectionConflict(e.currentRevision(), e); }
    }
    @Override
    public Result inherit(UUID defenseId, UUID sourceSnapshotId, UUID targetSnapshotId, List<String> retainedDocumentIds) {
        if (sourceSnapshotId == null || targetSnapshotId == null || retainedDocumentIds == null
                || new java.util.HashSet<>(retainedDocumentIds).size() != retainedDocumentIds.size())
            throw new IllegalArgumentException("Укажите исходную и новую карточки и уникальные сохраняемые документы");
        if (sourceSnapshotId.equals(targetSnapshotId)) throw new IllegalArgumentException("Нужна новая карточка для переноса правок");
        var source = snapshot(defenseId, sourceSnapshotId); var target = snapshot(defenseId, targetSnapshotId);
        if (target.version() <= source.version()) throw new IllegalArgumentException("Нельзя переносить правки в более раннюю карточку");
        var retained = source.card().documents().stream().filter(d -> retainedDocumentIds.contains(d.id())).toList();
        if (retained.size() != new java.util.HashSet<>(retainedDocumentIds).size()
                || retained.stream().anyMatch(d -> !target.card().documents().contains(d)))
            throw new IllegalArgumentException("Перенос возможен только для неизменённых документов");
        var before = find(defenseId, sourceSnapshotId); var after = find(defenseId, targetSnapshotId);
        var touched = new java.util.HashSet<String>();
        after.history().forEach(r -> r.changes().forEach(c -> touched.add(c.fieldKey())));
        boolean identityUnchanged = source.card().documents().stream().filter(d -> List.of("ABSTRACT", "DISSERTATION").contains(d.kind()))
                .allMatch(d -> retainedDocumentIds.contains(d.id()));
        var people = new java.util.HashSet<String>(); retained.forEach(d -> d.participants().forEach(p -> people.add(p.id())));
        var changes = before.values().entrySet().stream().filter(e -> !touched.contains(e.getKey()) && after.originalValues().containsKey(e.getKey()))
                .filter(e -> e.getKey().startsWith("identity.") ? identityUnchanged && java.util.Objects.equals(before.originalValues().get(e.getKey()), after.originalValues().get(e.getKey()))
                        : retained.stream().anyMatch(d -> e.getKey().startsWith("review." + d.id() + "."))
                        || people.stream().anyMatch(id -> e.getKey().startsWith("participant." + id + ".")))
                .map(e -> new Change(e.getKey(), "SET", e.getValue())).toList();
        String comment = "Перенос из карточки " + sourceSnapshotId + ", редакция правок " + before.revision() + ". Исходный журнал сохранён.";
        var commands = changes.stream().map(c -> new CardReview.Change(c.fieldKey(), CardReview.Operation.SET, c.value())).toList();
        var review = reviews.inherit(defenseId, targetSnapshotId, after.revision(), after.originalValues().keySet(), commands,
                sourceSnapshotId, before.revision(), comment, Instant.now().truncatedTo(ChronoUnit.MICROS));
        return result(defenseId, targetSnapshotId, after.originalValues(), review);
    }

    private DefenseExtractions.Snapshot snapshot(UUID defenseId, UUID snapshotId) {
        return extractions.find(defenseId, snapshotId).orElseThrow(() -> new NoSuchElementException("Версия защиты не найдена"));
    }

    @Override public Result inheritReanalysis(UUID defenseId, UUID sourceSnapshotId, UUID targetSnapshotId) {
        var source = snapshot(defenseId, sourceSnapshotId); var target = snapshot(defenseId, targetSnapshotId);
        if (target.version() <= source.version() || source.card().documents().size() != target.card().documents().size()
                || source.card().documents().stream().anyMatch(d -> target.card().documents().stream().noneMatch(n -> n.id().equals(d.id()) && n.sha256().equals(d.sha256()) && n.kind().equals(d.kind()) && n.pages().equals(d.pages()))))
            throw new IllegalArgumentException("Перенос разбора возможен только для тех же файлов и неизменённого текста страниц");
        var before = find(defenseId, sourceSnapshotId); var after = find(defenseId, targetSnapshotId);
        var touched = new java.util.HashSet<String>();
        after.history().forEach(r -> r.changes().forEach(c -> touched.add(c.fieldKey())));
        var unchangedPeople = new java.util.HashSet<String>();
        source.card().documents().forEach(d -> d.participants().stream().filter(p -> target.card().documents().stream()
                .filter(n -> n.id().equals(d.id())).anyMatch(n -> n.participants().contains(p))).forEach(p -> unchangedPeople.add(p.id())));
        var changes = before.values().entrySet().stream()
                .filter(e -> after.originalValues().containsKey(e.getKey()) && !touched.contains(e.getKey()))
                .filter(e -> e.getKey().startsWith("identity.") || e.getKey().startsWith("review.")
                        || unchangedPeople.stream().anyMatch(id -> e.getKey().startsWith("participant." + id + ".")))
                .map(e -> new CardReview.Change(e.getKey(), CardReview.Operation.SET, e.getValue())).toList();
        var review = reviews.inherit(defenseId, targetSnapshotId, after.revision(), after.originalValues().keySet(), changes,
                sourceSnapshotId, before.revision(), "Ручные правки перенесены после разбора того же текста; требуется повторная проверка.",
                Instant.now().truncatedTo(ChronoUnit.MICROS));
        return result(defenseId, targetSnapshotId, after.originalValues(), review);
    }

    private static Map<String, String> originalValues(ExtractDocuments.Card card) {
        var result = new LinkedHashMap<String, String>();
        for (String field : ru.mirea.dissertation.documents.domain.IdentityResolver.FIELDS) {
            var extracted = card.canonicalFields().get(field);
            // Older snapshots contain only four canonical fields. Resolve the two additions
            // from their existing evidence without changing the immutable snapshot.
            if (extracted == null && List.of("workplace", "supervisor").contains(field)) {
                var candidates = new java.util.ArrayList<ru.mirea.dissertation.documents.domain.IdentityResolver.Candidate>();
                for (var document : card.documents()) {
                    var values = document.fields().get(field);
                    if (values != null) for (int i = 0; i < values.values().size(); i++)
                        candidates.add(new ru.mirea.dissertation.documents.domain.IdentityResolver.Candidate(document.id(), document.kind(), field, i, values.values().get(i).value(), ""));
                }
                result.put("identity." + field, ru.mirea.dissertation.documents.domain.IdentityResolver.resolve(candidates).get(field).suggestedValue());
            } else result.put("identity." + field, extracted == null || extracted.suggestedValue() == null ? "" : extracted.suggestedValue());
        }
        for (var document : card.documents()) for (var person : document.participants()) {
            var fields = person.role().equals("LEADING_ORGANIZATION") ? List.of("organization")
                    : List.of("name", "degree", "academicTitle", "organization", "position");
            for (String field : fields) {
                var extracted = person.fields().get(field);
                result.put("participant." + person.id() + "." + field, extracted == null ? ""
                        : String.join("\n", extracted.values().stream().map(ExtractDocuments.Evidence::value).toList()));
            }
        }
        for (var document : card.documents()) {
            if (!List.of("SUPERVISOR_REVIEW", "OPPONENT_REVIEW", "LEADING_ORGANIZATION_REVIEW", "ABSTRACT_REVIEW").contains(document.kind())) continue;
            for (String field : List.of("reviewAuthor", "reviewDegree", "reviewPosition", "reviewDate", "reviewOrganization", "assessment")) {
                var extracted = document.fields().get(field);
                result.put("review." + document.id() + "." + field, extracted == null ? ""
                        : String.join("\n", extracted.values().stream().map(ExtractDocuments.Evidence::value).toList()));
            }
        }
        return result;
    }

    private static Result result(UUID defense, UUID snapshot, Map<String, String> fields, CardReview review) {
        return new Result(defense, snapshot, review.revision(), fields, review.values(), review.history().stream().map(revision ->
                new Revision(revision.revision(), revision.savedAt(), revision.actor(), revision.comment(), revision.changes().stream().map(change ->
                        new FieldChange(change.fieldKey(), change.previousOverride(), change.value(), change.operation().name())).toList(),
                        revision.inheritedFrom() == null ? null : new InheritedFrom(revision.inheritedFrom().snapshotId(), revision.inheritedFrom().revision()))).toList());
    }
}
