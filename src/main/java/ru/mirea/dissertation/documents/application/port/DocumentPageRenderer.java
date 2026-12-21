package ru.mirea.dissertation.documents.application.port;

public interface DocumentPageRenderer {
    byte[] png(byte[] original, int page);
}
