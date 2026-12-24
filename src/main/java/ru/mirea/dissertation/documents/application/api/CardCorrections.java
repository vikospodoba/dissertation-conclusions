package ru.mirea.dissertation.documents.application.api;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface CardCorrections {
    Result find(UUID defenseId, UUID snapshotId);
    default Result save(UUID defenseId, UUID snapshotId, int expectedRevision, List<Change> changes, String comment) {
        return save(defenseId, snapshotId, expectedRevision, changes, comment, "LOCAL_USER");
    }
    Result save(UUID defenseId, UUID snapshotId, int expectedRevision, List<Change> changes, String comment, String actor);
    Result inherit(UUID defenseId, UUID sourceSnapshotId, UUID targetSnapshotId, List<String> retainedDocumentIds);
    Result inheritReanalysis(UUID defenseId, UUID sourceSnapshotId, UUID targetSnapshotId);

    record Change(String fieldKey, String operation, String value) {}
    record FieldChange(String fieldKey, String previousOverride, String value, String operation) {}
    record InheritedFrom(UUID snapshotId, int revision) {}
    record Revision(int revision, Instant savedAt, String actor, String comment, List<FieldChange> changes, InheritedFrom inheritedFrom) {
        public Revision { changes = List.copyOf(changes); }
        public Revision(int revision, Instant savedAt, String actor, String comment, List<FieldChange> changes) {
            this(revision, savedAt, actor, comment, changes, null);
        }
    }
    record Result(UUID defenseId, UUID snapshotId, int revision, Map<String, String> originalValues,
                  Map<String, String> values, List<Revision> history) {
        public Result {
            originalValues = Collections.unmodifiableMap(new LinkedHashMap<>(originalValues));
            values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
            history = List.copyOf(history);
        }
    }
}
