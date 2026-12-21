package ru.mirea.dissertation.documents.application.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Immutable extraction snapshots belonging to one defense. */
public interface DefenseExtractions {
    Snapshot save(UUID defenseId, List<ExtractDocuments.Input> documents);
    Snapshot saveOnce(UUID defenseId, UUID operationId, UUID expectedSnapshotId, List<ExtractDocuments.Input> documents);
    Snapshot extendOnce(UUID defenseId, UUID operationId, UUID expectedSnapshotId, List<String> retainedDocumentIds, List<ExtractDocuments.Input> additions);
    Snapshot reanalyze(UUID defenseId, UUID snapshotId, UUID operationId);
    Optional<Snapshot> latest(UUID defenseId);
    Optional<Snapshot> find(UUID defenseId, UUID snapshotId);
    Optional<Original> original(UUID defenseId, UUID snapshotId, String documentId);

    record Snapshot(UUID id, UUID defenseId, int version, Instant createdAt, String schemaVersion,
                    ExtractDocuments.Card card) {}
    record Original(String documentId, String filename, byte[] content, ExtractDocuments.OcrSupplement ocr) {
        public Original { content = content.clone(); }
        @Override public byte[] content() { return content.clone(); }
    }
}
