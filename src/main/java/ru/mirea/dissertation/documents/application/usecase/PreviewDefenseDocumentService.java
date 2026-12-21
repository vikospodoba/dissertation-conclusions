package ru.mirea.dissertation.documents.application.usecase;

import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.documents.application.api.PreviewDefenseDocument;
import ru.mirea.dissertation.documents.application.port.DocumentPageRenderer;

@Service
final class PreviewDefenseDocumentService implements PreviewDefenseDocument {
    private final DefenseExtractions extractions;
    private final DocumentPageRenderer renderer;

    PreviewDefenseDocumentService(DefenseExtractions extractions, DocumentPageRenderer renderer) {
        this.extractions = extractions;
        this.renderer = renderer;
    }

    @Override public byte[] png(UUID defenseId, UUID snapshotId, String documentId, int page) {
        var original = extractions.original(defenseId, snapshotId, documentId)
                .orElseThrow(() -> new NoSuchElementException("Исходный документ не найден"));
        if (page < 1 || page > 1000) throw new IllegalArgumentException("Номер страницы должен быть от 1 до 1000");
        return renderer.png(original.content(), page);
    }
}
