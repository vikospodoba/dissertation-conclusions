package ru.mirea.dissertation.documents.application.api;

public final class PreviewUnavailableException extends RuntimeException {
    public PreviewUnavailableException(Throwable cause) {
        super("Не удалось показать страницу PDF. Скачайте оригинал для проверки.", cause);
    }
}
