package ru.mirea.dissertation.documents.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Original;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions.Snapshot;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Card;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.OcrSupplement;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

@Repository
@Profile("postgres & !dev")
class PostgresExtractionArchive implements ExtractionArchive {
    private final JdbcClient jdbc;
    private final JsonMapper json;
    PostgresExtractionArchive(JdbcClient jdbc, JsonMapper json) { this.jdbc = jdbc; this.json = json; }

    @Override @Transactional
    public Snapshot append(UUID defenseId, Card card, List<Original> originals) {
        return insert(defenseId, null, null, card, originals);
    }
    @Override @Transactional
    public Snapshot appendOnce(UUID defenseId, UUID operationId, UUID expectedSnapshotId, Card card, List<Original> originals) {
        return insert(defenseId, operationId, expectedSnapshotId, card, originals);
    }
    private Snapshot insert(UUID defenseId, UUID operationId, UUID expectedSnapshotId, Card card, List<Original> originals) {
        // Serialize version allocation for a defense; no OCR or model calls under this lock.
        if (jdbc.sql("SELECT id FROM defenses WHERE id = :id FOR UPDATE").param("id", defenseId)
                .query(UUID.class).optional().isEmpty()) throw new NoSuchElementException("Защита не найдена");
        if (operationId != null) {
            var existing = jdbc.sql("SELECT * FROM defense_extractions WHERE defense_id = :defense AND operation_id = :op")
                    .param("defense", defenseId).param("op", operationId).query(this::snapshot).optional();
            if (existing.isPresent()) return existing.get();
            if (!java.util.Objects.equals(latest(defenseId).map(Snapshot::id).orElse(null), expectedSnapshotId))
                throw new ru.mirea.dissertation.documents.application.api.StaleDocumentSet();
        }
        int version = jdbc.sql("SELECT COALESCE(MAX(version), 0) + 1 FROM defense_extractions WHERE defense_id = :id")
                .param("id", defenseId).query(Integer.class).single();
        var snapshot = new Snapshot(UUID.randomUUID(), defenseId, version,
                Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS), "extraction-2", card);
        jdbc.sql("""
                INSERT INTO defense_extractions (id, defense_id, version, created_at, schema_version, card_json, operation_id)
                VALUES (:id, :defense, :version, :created, :schema, CAST(:card AS jsonb), :operation)
                """)
                .param("id", snapshot.id()).param("defense", defenseId).param("version", version)
                .param("created", OffsetDateTime.ofInstant(snapshot.createdAt(), java.time.ZoneOffset.UTC))
                .param("schema", snapshot.schemaVersion()).param("card", json.writeValueAsString(card))
                .param("operation", operationId, java.sql.Types.OTHER).update();
        for (var original : originals) jdbc.sql("""
                INSERT INTO extraction_originals (extraction_id, document_id, filename, content, ocr_json)
                VALUES (:extraction, :document, :filename, :content, CAST(:ocr AS jsonb))
                """)
                .param("extraction", snapshot.id()).param("document", original.documentId())
                .param("filename", original.filename()).param("content", original.content())
                .param("ocr", original.ocr() == null ? null : json.writeValueAsString(original.ocr()), java.sql.Types.VARCHAR).update();
        return snapshot;
    }
    @Override public Optional<Snapshot> latest(UUID defenseId) {
        return jdbc.sql("SELECT * FROM defense_extractions WHERE defense_id = :defense ORDER BY version DESC LIMIT 1")
                .param("defense", defenseId).query(this::snapshot).optional();
    }
    @Override public Optional<Snapshot> byOperation(UUID defenseId, UUID operationId) {
        return jdbc.sql("SELECT * FROM defense_extractions WHERE defense_id=:defense AND operation_id=:operation")
                .param("defense",defenseId).param("operation",operationId).query(this::snapshot).optional();
    }
    @Override public Optional<Snapshot> find(UUID defenseId, UUID snapshotId) {
        return jdbc.sql("SELECT * FROM defense_extractions WHERE defense_id = :defense AND id = :id")
                .param("defense", defenseId).param("id", snapshotId).query(this::snapshot).optional();
    }
    @Override public Optional<Original> original(UUID defenseId, UUID snapshotId, String documentId) {
        return jdbc.sql("""
                SELECT o.* FROM extraction_originals o JOIN defense_extractions e ON e.id = o.extraction_id
                WHERE e.defense_id = :defense AND e.id = :id AND o.document_id = :document
                """).param("defense", defenseId).param("id", snapshotId).param("document", documentId)
                .query((row, number) -> new Original(row.getString("document_id"), row.getString("filename"),
                        row.getBytes("content"), row.getString("ocr_json") == null ? null
                                : json.readValue(row.getString("ocr_json"), OcrSupplement.class))).optional();
    }
    private Snapshot snapshot(ResultSet row, int number) throws SQLException {
        return new Snapshot(row.getObject("id", UUID.class), row.getObject("defense_id", UUID.class),
                row.getInt("version"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getString("schema_version"), json.readValue(row.getString("card_json"), Card.class));
    }
}
