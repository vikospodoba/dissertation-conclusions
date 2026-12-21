package ru.mirea.dissertation.documents.application.usecase;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.defense.application.api.GetDefenseUseCase;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

@Service
public class DefenseExtractionsService implements DefenseExtractions {
    private final GetDefenseUseCase defenses;
    private final ExtractDocuments extraction;
    private final ExtractionArchive archive;

    public DefenseExtractionsService(GetDefenseUseCase defenses, ExtractDocuments extraction, ExtractionArchive archive) {
        this.defenses = defenses;
        this.extraction = extraction;
        this.archive = archive;
    }

    @Override public Snapshot save(UUID defenseId, List<ExtractDocuments.Input> documents) {
        return process(defenseId, null, null, documents);
    }
    @Override public Snapshot saveOnce(UUID defenseId, UUID operationId, UUID expectedSnapshotId, List<ExtractDocuments.Input> documents) {
        if (operationId == null) throw new IllegalArgumentException("Нужен идентификатор операции");
        var existing = archive.byOperation(defenseId, operationId);
        if (existing.isPresent()) return existing.get();
        return process(defenseId, operationId, expectedSnapshotId, documents);
    }
    private Snapshot process(UUID defenseId, UUID operationId, UUID expectedSnapshotId, List<ExtractDocuments.Input> documents) {
        if (defenses.findById(defenseId).isEmpty()) throw new NoSuchElementException("Защита не найдена");
        var card = extraction.extract(documents); // Slow work stays outside the archive transaction.
        var originals = new ArrayList<Original>();
        for (int i = 0; i < documents.size(); i++) {
            var input = documents.get(i);
            originals.add(new Original(card.documents().get(i).id(), input.filename(), input.content(), input.ocr()));
        }
        if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Обработка прервана");
        return operationId == null ? archive.append(defenseId, card, List.copyOf(originals))
                : archive.appendOnce(defenseId, operationId, expectedSnapshotId, card, List.copyOf(originals));
    }
    @Override public Snapshot extendOnce(UUID defenseId, UUID operationId, UUID expectedSnapshotId, List<String> retainedDocumentIds, List<ExtractDocuments.Input> additions) {
        if (operationId == null || expectedSnapshotId == null) throw new IllegalArgumentException("Нужны ключ операции и исходная версия комплекта");
        var existing = archive.byOperation(defenseId, operationId);
        if (existing.isPresent()) return existing.get();
        var source = archive.find(defenseId, expectedSnapshotId).orElseThrow(() -> new NoSuchElementException("Исходный комплект не найден"));
        var card = extraction.extend(source.card(), retainedDocumentIds, additions);
        var originals = new ArrayList<Original>();
        for (var doc : source.card().documents()) if (retainedDocumentIds.contains(doc.id()))
            originals.add(archive.original(defenseId, expectedSnapshotId, doc.id()).orElseThrow(() -> new IllegalStateException("Исходный файл недоступен: " + doc.filename())));
        for (int i = 0; i < additions.size(); i++) {
            var input = additions.get(i); var doc = card.documents().get(originals.size());
            originals.add(new Original(doc.id(), input.filename(), input.content(), input.ocr()));
        }
        long totalBytes = 0;
        for (var original : originals) totalBytes += original.content().length;
        if (totalBytes > 150L * 1024 * 1024) throw new IllegalArgumentException("Общий размер новой версии комплекта превышает 150 МБ");
        if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Обработка прервана");
        return archive.appendOnce(defenseId, operationId, expectedSnapshotId, card, originals);
    }
    @Override public Optional<Snapshot> latest(UUID defenseId) { return archive.latest(defenseId); }
    @Override public Snapshot reanalyze(UUID defenseId,UUID snapshotId,UUID operationId) {
        if(operationId==null)throw new IllegalArgumentException("Нужен ключ операции");
        var existing=archive.byOperation(defenseId,operationId);if(existing.isPresent())return existing.get();
        var source=archive.find(defenseId,snapshotId).orElseThrow(()->new NoSuchElementException("Карточка не найдена"));
        var originals=source.card().documents().stream().map(d->archive.original(defenseId,snapshotId,d.id())
                .orElseThrow(()->new IllegalStateException("Оригинал документа недоступен: "+d.filename()))).toList();
        return archive.appendOnce(defenseId,operationId,snapshotId,extraction.reanalyze(source.card()),originals);
    }
    @Override public Optional<Snapshot> find(UUID defenseId, UUID snapshotId) { return archive.find(defenseId, snapshotId); }
    @Override public Optional<Original> original(UUID defenseId, UUID snapshotId, String documentId) {
        return archive.original(defenseId, snapshotId, documentId);
    }
}
