package ru.mirea.dissertation.documents.application.port;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Original;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Snapshot;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Card;

public interface ExtractionArchive {
    Snapshot append(UUID defenseId, Card card, List<Original> originals);
    Snapshot appendOnce(UUID defenseId, UUID operationId, UUID expectedSnapshotId, Card card, List<Original> originals);
    Optional<Snapshot> byOperation(UUID defenseId, UUID operationId);
    Optional<Snapshot> latest(UUID defenseId);
    Optional<Snapshot> find(UUID defenseId, UUID snapshotId);
    Optional<Original> original(UUID defenseId, UUID snapshotId, String documentId);
}
