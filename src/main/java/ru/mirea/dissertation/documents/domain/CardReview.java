package ru.mirea.dissertation.documents.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Manual overrides of a single immutable extraction snapshot. */
public record CardReview(int revision, Map<String, String> values, List<Revision> history) {
    public CardReview {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        history = List.copyOf(history);
    }

    public static CardReview empty() { return new CardReview(0, Map.of(), List.of()); }

    public CardReview change(int expectedRevision, Set<String> allowedFields, List<Change> changes,
                             String comment, Instant now) {
        return change(expectedRevision, allowedFields, changes, comment, now, "LOCAL_USER");
    }
    public CardReview change(int expectedRevision, Set<String> allowedFields, List<Change> changes,
                             String comment, Instant now, String actor) {
        if (actor == null || actor.isBlank() || actor.length() > 200) throw new IllegalArgumentException("Укажите имя проверяющего до 200 символов");
        if (expectedRevision < 0) throw new IllegalArgumentException("Некорректная версия правок");
        if (revision != expectedRevision) throw new Conflict(revision);
        if (changes == null || changes.isEmpty() || changes.size() > 250)
            throw new IllegalArgumentException("Нужно от 1 до 250 изменений за один запрос");
        if (comment != null && comment.length() > 1000)
            throw new IllegalArgumentException("Комментарий не должен превышать 1000 символов");
        var next = new LinkedHashMap<>(values);
        var logged = new ArrayList<FieldChange>();
        var used = new HashSet<String>();
        for (var change : changes) {
            if (change == null || change.fieldKey() == null || !allowedFields.contains(change.fieldKey()) || !used.add(change.fieldKey()))
                throw new IllegalArgumentException("Неизвестное или повторяющееся поле карточки");
            if (change.operation() == null) throw new IllegalArgumentException("Укажите действие SET или RESET");
            String previous = next.get(change.fieldKey());
            if (change.operation() == Operation.SET) {
                if (change.value() == null || change.value().length() > 10000)
                    throw new IllegalArgumentException("Значение поля должно содержать не более 10000 символов");
                if (!change.value().equals(previous)) {
                    next.put(change.fieldKey(), change.value());
                    logged.add(new FieldChange(change.fieldKey(), previous, change.value(), Operation.SET));
                }
            } else {
                if (change.value() != null) throw new IllegalArgumentException("Для RESET значение не передаётся");
                if (next.containsKey(change.fieldKey())) {
                    next.remove(change.fieldKey());
                    logged.add(new FieldChange(change.fieldKey(), previous, null, Operation.RESET));
                }
            }
        }
        if (logged.isEmpty()) return this;
        var updatedHistory = new ArrayList<>(history);
        updatedHistory.add(new Revision(revision + 1, now, actor.trim(), comment == null ? "" : comment.trim(), logged));
        return new CardReview(revision + 1, next, updatedHistory);
    }

    public enum Operation { SET, RESET }
    public CardReview inherit(int expectedRevision, Set<String> allowedFields, List<Change> changes,
                              java.util.UUID sourceSnapshotId, int sourceRevision, String comment, Instant now) {
        if (revision != expectedRevision) throw new Conflict(revision);
        if (sourceSnapshotId == null || sourceRevision < 0) throw new IllegalArgumentException("Некорректное основание переноса");
        if (history.stream().anyMatch(r -> r.inheritedFrom() != null && r.inheritedFrom().snapshotId().equals(sourceSnapshotId))) return this;
        var updated = this;
        for (int start = 0; start < changes.size(); start += 250)
            updated = updated.change(updated.revision(), allowedFields, changes.subList(start, Math.min(start + 250, changes.size())), comment, now, "SYSTEM_COPY");
        var logged = updated.history().subList(history.size(), updated.history().size()).stream().flatMap(r -> r.changes().stream()).toList();
        var next = new ArrayList<>(history);
        next.add(new Revision(revision + 1, now, "SYSTEM_COPY", comment, logged, new Inheritance(sourceSnapshotId, sourceRevision)));
        return new CardReview(revision + 1, updated.values(), next);
    }
    public record Inheritance(java.util.UUID snapshotId, int revision) {}
    public record Change(String fieldKey, Operation operation, String value) {}
    public record FieldChange(String fieldKey, String previousOverride, String value, Operation operation) {}
    public record Revision(int revision, Instant savedAt, String actor, String comment, List<FieldChange> changes, Inheritance inheritedFrom) {
        public Revision { changes = List.copyOf(changes); }
        public Revision(int revision, Instant savedAt, String actor, String comment, List<FieldChange> changes) {
            this(revision, savedAt, actor, comment, changes, null);
        }
    }
    public static final class Conflict extends RuntimeException {
        private final int currentRevision;
        public Conflict(int currentRevision) {
            super("Правки уже изменены в другом окне. Обновите сохранённые правки и сверьте свой черновик.");
            this.currentRevision = currentRevision;
        }
        public int currentRevision() { return currentRevision; }
    }
}
