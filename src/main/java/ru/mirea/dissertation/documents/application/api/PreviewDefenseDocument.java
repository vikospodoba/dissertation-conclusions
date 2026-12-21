package ru.mirea.dissertation.documents.application.api;

import java.util.UUID;

/** A bounded visual preview of one physical page of an archived original. */
public interface PreviewDefenseDocument {
    byte[] png(UUID defenseId, UUID snapshotId, String documentId, int page);
}
