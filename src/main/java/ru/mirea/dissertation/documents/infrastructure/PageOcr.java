package ru.mirea.dissertation.documents.infrastructure;

import java.awt.image.BufferedImage;

/** Replaceable page reader inside the PDF infrastructure adapter. */
public interface PageOcr {
    boolean isConfigured();
    String method();
    Result recognize(BufferedImage image);
    record Result(String text, String issue) {}
}
