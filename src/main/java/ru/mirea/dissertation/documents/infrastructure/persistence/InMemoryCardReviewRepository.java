package ru.mirea.dissertation.documents.infrastructure.persistence;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.documents.application.port.CardReviewRepository;
import ru.mirea.dissertation.documents.domain.CardReview;

@Repository
@Profile("dev")
class InMemoryCardReviewRepository implements CardReviewRepository {
    private record Key(UUID defenseId, UUID snapshotId) {}
    private final Map<Key, CardReview> reviews = new HashMap<>();

    @Override public synchronized Optional<CardReview> find(UUID defenseId, UUID snapshotId) {
        return Optional.ofNullable(reviews.get(new Key(defenseId, snapshotId)));
    }
    @Override public synchronized CardReview save(UUID defenseId, UUID snapshotId, int expectedRevision,
            Set<String> allowedFields, List<CardReview.Change> changes, String comment, Instant now, String actor) {
        var key = new Key(defenseId, snapshotId);
        var current = reviews.getOrDefault(key, CardReview.empty());
        var updated = current.change(expectedRevision, allowedFields, changes, comment, now, actor);
        if (updated != current) reviews.put(key, updated);
        return updated;
    }
    @Override public synchronized CardReview inherit(UUID defenseId, UUID snapshotId, int expectedRevision, Set<String> allowedFields,
            List<CardReview.Change> changes, UUID sourceSnapshotId, int sourceRevision, String comment, Instant now) {
        var key = new Key(defenseId, snapshotId); var current = reviews.getOrDefault(key, CardReview.empty());
        var updated = current.inherit(expectedRevision, allowedFields, changes, sourceSnapshotId, sourceRevision, comment, now);
        if (updated != current) reviews.put(key, updated);
        return updated;
    }
}
