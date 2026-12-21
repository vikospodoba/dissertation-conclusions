package ru.mirea.dissertation.documents.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import ru.mirea.dissertation.documents.domain.CardReview;

public interface CardReviewRepository {
    Optional<CardReview> find(UUID defenseId, UUID snapshotId);
    default CardReview save(UUID defenseId, UUID snapshotId, int expectedRevision, Set<String> allowedFields,
                    List<CardReview.Change> changes, String comment, Instant now) {
        return save(defenseId, snapshotId, expectedRevision, allowedFields, changes, comment, now, "LOCAL_USER");
    }
    CardReview save(UUID defenseId, UUID snapshotId, int expectedRevision, Set<String> allowedFields,
                    List<CardReview.Change> changes, String comment, Instant now, String actor);
    CardReview inherit(UUID defenseId, UUID snapshotId, int expectedRevision, Set<String> allowedFields,
                       List<CardReview.Change> changes, UUID sourceSnapshotId, int sourceRevision, String comment, Instant now);
}
