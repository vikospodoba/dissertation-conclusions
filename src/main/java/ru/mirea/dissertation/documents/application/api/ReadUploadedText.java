package ru.mirea.dissertation.documents.application.api;

/** Reads local text DOCX without interpreting the content as extraction instructions. */
public interface ReadUploadedText {
    String docx(String filename, byte[] content);
}
