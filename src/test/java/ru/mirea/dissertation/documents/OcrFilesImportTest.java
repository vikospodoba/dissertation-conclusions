package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.*;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;

class OcrFilesImportTest {
    @Test void excludesMalformedImageMarkersAndKeepsUtf16Offsets() {
        String text = "IMAGE_{{{кандидата выдуманных наук 🖊}}\nТестовый Иван Иванович\nкандидата технических наук";
        var ocr = new OcrSupplement("scan.pdf", 2, null, List.of(new OcrPage(1, text)));
        var doc = service.extract(List.of(new Input("scan.pdf", "ABSTRACT", new byte[]{1}, 1, 2, ocr))).documents().getFirst();
        assertThat(doc.fields().get("degree").values()).hasSize(1);
        var value = doc.fields().get("degree").values().getFirst();
        assertThat(value.value()).isEqualTo("кандидата технических наук");
        assertThat(text.substring(value.start(), value.end())).isEqualTo(value.quote());
    }
    private final ExtractDocumentsService service = new ExtractDocumentsService(bytes -> new ReadDocument.Result(
            List.of(new ReadDocument.Page(1, "", "Нет текста"),
                    new ReadDocument.Page(2, "кандидата технических наук", "")), ""));

    @Test void importsLegacyJsonWithoutInventedDescriptionsAndPreservesOriginalText() {
        var ocr = new OcrSupplement("scan.pdf", 2, null, List.of(
                new OcrPage(1, "IMAGE_{{{кандидата выдуманных наук}}}\nТюренков Евгений Сергеевич\nкандидата технических наук"),
                new OcrPage(2, "Текст модели не должен заменять читаемый оригинал")));
        var doc = service.extract(List.of(new Input("scan.pdf", "ABSTRACT", new byte[]{1}, 1, 2, ocr))).documents().getFirst();
        assertThat(doc.reasons()).anyMatch(r -> r.contains("sourceSha256"));
        assertThat(doc.fields().get("degree").values()).hasSize(1);
        var value = doc.fields().get("degree").values().getFirst();
        assertThat(value.value()).isEqualTo("кандидата технических наук");
        assertThat(value.method()).isEqualTo("OCRFILES_TRANSCRIPTION");
        assertThat(value.page()).isEqualTo(1);
        assertThat(ocr.pages().getFirst().text().substring(value.start(), value.end())).isEqualTo(value.quote());
    }

    @Test void rejectsWrongOriginalAndRepeatedPages() {
        for (var ocr : List.of(
                new OcrSupplement("other.pdf", 2, null, List.of(new OcrPage(1, "text"))),
                new OcrSupplement("scan.pdf", 3, null, List.of(new OcrPage(1, "text"))),
                new OcrSupplement("scan.pdf", 2, "wrong-hash", List.of(new OcrPage(1, "text"))),
                new OcrSupplement("scan.pdf", 2, null, List.of(new OcrPage(1, "text"), new OcrPage(1, "text"))),
                new OcrSupplement("scan.pdf", 2, null, List.of(new OcrPage(3, "text"))))) {
            assertThatThrownBy(() -> service.extract(List.of(new Input("scan.pdf", "ABSTRACT", new byte[]{1}, 1, 2, ocr))))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void failedOcrIsNotFieldContentAndUnprocessedPagesRemainUncertain() {
        var ocr = new OcrSupplement("scan.pdf", 2, null,
                List.of(new OcrPage(1, "<!-- OCR failed for page 1: кандидата технических наук -->")));
        var doc = service.extract(List.of(new Input("scan.pdf", "ABSTRACT", new byte[]{1}, 1, 2, ocr))).documents().getFirst();
        assertThat(doc.fields().get("degree").values()).isEmpty();
        assertThat(doc.fields().get("degree").status()).isEqualTo("требуется ручная проверка");
        assertThat(doc.reasons()).anyMatch(r -> r.contains("OcrFiles сообщил"));
    }
}
