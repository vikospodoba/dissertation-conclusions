package ru.mirea.dissertation.documents.infrastructure.persistence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Original;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Snapshot;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Card;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

/** Development only; PostgreSQL is required for persistence across restarts. */
@Repository
@Profile("dev")
class InMemoryExtractionArchive implements ExtractionArchive {
    private final Map<UUID, List<Snapshot>> snapshots = new HashMap<>();
    private final Map<UUID, List<Original>> sources = new HashMap<>();
    private record Operation(UUID defenseId, UUID id) {}
    private final Map<Operation, Snapshot> operations = new HashMap<>();
    @Override public synchronized Snapshot appendOnce(UUID defenseId, UUID operationId, UUID expectedSnapshotId, Card card, List<Original> originals) {
        var key = new Operation(defenseId, operationId);
        if (operations.containsKey(key)) return operations.get(key);
        if (!java.util.Objects.equals(latest(defenseId).map(Snapshot::id).orElse(null), expectedSnapshotId))
            throw new ru.mirea.dissertation.documents.application.api.StaleDocumentSet();
        var result = append(defenseId, card, originals); operations.put(key, result); return result;
    }

    @Override public synchronized Snapshot append(UUID defenseId, Card card, List<Original> originals) {
        var versions = snapshots.computeIfAbsent(defenseId, ignored -> new ArrayList<>());
        var snapshot = new Snapshot(UUID.randomUUID(), defenseId, versions.size() + 1, Instant.now(), "extraction-2", card);
        versions.add(snapshot);
        sources.put(snapshot.id(), List.copyOf(originals));
        return snapshot;
    }
    @Override public synchronized Optional<Snapshot> latest(UUID defenseId) {
        var versions = snapshots.get(defenseId);
        return versions == null || versions.isEmpty() ? Optional.empty() : Optional.of(versions.getLast());
    }
    @Override public synchronized Optional<Snapshot> byOperation(UUID defenseId, UUID operationId) { return Optional.ofNullable(operations.get(new Operation(defenseId,operationId))); }
    @Override public synchronized Optional<Snapshot> find(UUID defenseId, UUID snapshotId) {
        return snapshots.getOrDefault(defenseId, List.of()).stream().filter(s -> s.id().equals(snapshotId)).findFirst();
    }
    @Override public synchronized Optional<Original> original(UUID defenseId, UUID snapshotId, String documentId) {
        if (find(defenseId, snapshotId).isEmpty()) return Optional.empty();
        return sources.getOrDefault(snapshotId, List.of()).stream().filter(s -> s.documentId().equals(documentId)).findFirst();
    }
}
