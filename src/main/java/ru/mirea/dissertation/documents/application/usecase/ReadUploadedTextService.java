package ru.mirea.dissertation.documents.application.usecase;

import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.documents.application.api.ReadUploadedText;
import ru.mirea.dissertation.documents.application.port.ReadDocument;

@Service
final class ReadUploadedTextService implements ReadUploadedText {
    private final ReadDocument reader;
    ReadUploadedTextService(ReadDocument reader) { this.reader = reader; }
    public String docx(String filename, byte[] content) {
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".docx") || filename.length() > 300
                || content == null || content.length < 4 || content.length > 5 * 1024 * 1024 || content[0] != 'P' || content[1] != 'K')
            throw new IllegalArgumentException("Нужен текстовый DOCX размером до 5 МБ");
        var result = reader.read(content);
        if (result.error() != null && !result.error().isBlank()) throw new IllegalArgumentException(result.error());
        if (!result.warnings().isEmpty() || result.pages().stream().anyMatch(p -> p.issue() != null && !p.issue().isBlank()))
            throw new IllegalArgumentException("DOCX содержит непрочитанные элементы или изображения. Загрузите полный текстовый документ.");
        String text = result.pages().stream().map(ReadDocument.Page::text).collect(Collectors.joining("\n"));
        if (text.isBlank() || text.length() > 2000000) throw new IllegalArgumentException("DOCX пуст или превышает 2 000 000 символов");
        return text;
    }
}
