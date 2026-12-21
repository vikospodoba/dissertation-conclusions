package ru.mirea.dissertation.documents.infrastructure.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.documents.application.port.CardReviewRepository;
import ru.mirea.dissertation.documents.domain.CardReview;

@Repository
@Profile("postgres & !dev")
class PostgresCardReviewRepository implements CardReviewRepository {
    private final JdbcClient jdbc;
    private final JsonMapper json;
    PostgresCardReviewRepository(JdbcClient jdbc, JsonMapper json) { this.jdbc = jdbc; this.json = json; }
    private record StoredValues(Map<String, String> fields, CardReview.Inheritance inheritedFrom) {}
    private record StoredRevision(Map<String, String> values, CardReview.Revision revision) {}

    @Override public Optional<CardReview> find(UUID defenseId, UUID snapshotId) {
        // One SELECT gives a consistent history and current values even during concurrent saves.
        var rows = jdbc.sql("""
                SELECT r.* FROM extraction_card_revisions r
                JOIN defense_extractions e ON e.id = r.extraction_id
                WHERE e.defense_id = :defense AND e.id = :snapshot ORDER BY r.revision
                """).param("defense", defenseId).param("snapshot", snapshotId).query((row, number) ->
                new StoredRevision(json.readValue(row.getString("values_json"), StoredValues.class).fields(),
                        new CardReview.Revision(row.getInt("revision"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                                row.getString("actor"), row.getString("comment"),
                                List.of(json.readValue(row.getString("changes_json"), CardReview.FieldChange[].class)),
                                json.readValue(row.getString("values_json"), StoredValues.class).inheritedFrom()))).list();
        if (rows.isEmpty()) return Optional.empty();
        return Optional.of(new CardReview(rows.getLast().revision().revision(), rows.getLast().values(),
                rows.stream().map(StoredRevision::revision).toList()));
    }

    @Override @Transactional
    public CardReview save(UUID defenseId, UUID snapshotId, int expectedRevision, Set<String> allowedFields,
                           List<CardReview.Change> changes, String comment, Instant now) {
        return save(defenseId, snapshotId, expectedRevision, allowedFields, changes, comment, now, "LOCAL_USER");
    }
    @Override @Transactional
    public CardReview save(UUID defenseId, UUID snapshotId, int expectedRevision, Set<String> allowedFields,
                           List<CardReview.Change> changes, String comment, Instant now, String actor) {
        lock(defenseId, snapshotId);
        var current = find(defenseId, snapshotId).orElseGet(CardReview::empty);
        return write(snapshotId, current, current.change(expectedRevision, allowedFields, changes, comment, now, actor));
    }
    @Override @Transactional public CardReview inherit(UUID defenseId, UUID snapshotId, int expectedRevision, Set<String> allowedFields,
            List<CardReview.Change> changes, UUID sourceSnapshotId, int sourceRevision, String comment, Instant now) {
        lock(defenseId, snapshotId);
        var current = find(defenseId, snapshotId).orElseGet(CardReview::empty);
        return write(snapshotId, current, current.inherit(expectedRevision, allowedFields, changes, sourceSnapshotId, sourceRevision, comment, now));
    }
    private void lock(UUID defenseId, UUID snapshotId) {
        if (jdbc.sql("SELECT id FROM defense_extractions WHERE defense_id = :defense AND id = :snapshot FOR UPDATE")
                .param("defense", defenseId).param("snapshot", snapshotId).query(UUID.class).optional().isEmpty())
            throw new NoSuchElementException("Версия защиты не найдена");
    }
    private CardReview write(UUID snapshotId, CardReview current, CardReview updated) {
        if (updated == current) return current;
        var revision = updated.history().getLast();
        jdbc.sql("""
                INSERT INTO extraction_card_revisions
                (extraction_id, revision, created_at, actor, comment, values_json, changes_json)
                VALUES (:snapshot, :revision, :created, :actor, :comment, CAST(:values AS jsonb), CAST(:changes AS jsonb))
                """).param("snapshot", snapshotId).param("revision", revision.revision())
                .param("created", OffsetDateTime.ofInstant(revision.savedAt(), ZoneOffset.UTC))
                .param("actor", revision.actor()).param("comment", revision.comment())
                .param("values", json.writeValueAsString(new StoredValues(updated.values(), revision.inheritedFrom())))
                .param("changes", json.writeValueAsString(revision.changes())).update();
        return updated;
    }
}
