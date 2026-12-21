package ru.mirea.dissertation.pipeline.application.api;
import java.time.Instant;
import java.util.*;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
public interface ExtractionJobs {
    Job enqueue(UUID defenseId, UUID requestKey, UUID expectedSnapshotId, List<ExtractDocuments.Input> inputs);
    Job enqueue(UUID defenseId, UUID requestKey, UUID expectedSnapshotId, List<ExtractDocuments.Input> inputs, List<String> retainedDocumentIds);
    Job find(UUID defenseId, UUID jobId);
    List<Job> list(UUID defenseId);
    Job retry(UUID defenseId, UUID jobId);
    void recoverInterrupted();
    void runNext();
    record Job(UUID id, UUID defenseId, UUID requestKey, UUID expectedSnapshotId, String state,
               int attempts, Instant createdAt, Instant startedAt, Instant finishedAt, UUID resultSnapshotId, String error,
               List<String> retainedDocumentIds) {
        public Job { retainedDocumentIds = retainedDocumentIds == null ? List.of() : List.copyOf(retainedDocumentIds); }
        public Job(UUID id, UUID defenseId, UUID requestKey, UUID expectedSnapshotId, String state, int attempts,
                   Instant createdAt, Instant startedAt, Instant finishedAt, UUID resultSnapshotId, String error) {
            this(id, defenseId, requestKey, expectedSnapshotId, state, attempts, createdAt, startedAt, finishedAt, resultSnapshotId, error, List.of());
        }
    }
}
