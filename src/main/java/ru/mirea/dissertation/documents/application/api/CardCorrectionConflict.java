package ru.mirea.dissertation.documents.application.api;

public final class CardCorrectionConflict extends RuntimeException {
    private final int currentRevision;
    public CardCorrectionConflict(int currentRevision, Throwable cause) {
        super("Правки уже изменены в другом окне. Обновите сохранённые правки и сверьте свой черновик.", cause);
        this.currentRevision = currentRevision;
    }
    public int currentRevision() { return currentRevision; }
}
