package ru.mirea.dissertation.documents.application.api;
public final class StaleDocumentSet extends RuntimeException {
    public StaleDocumentSet() { super("Комплект изменился во время обработки. Устаревший результат не применён."); }
}
