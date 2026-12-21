package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Input;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;
import ru.mirea.dissertation.documents.infrastructure.PdfDocumentReader;
import ru.mirea.dissertation.documents.infrastructure.TesseractOcr;

class ExtractionTest {
    @Test void preservesConflictsAndExactPageOffsets() {
        ReadDocument reader = bytes -> new ReadDocument.Result(List.of(
                new ReadDocument.Page(1, bytes[0] == 1 ? "ТЕМА ПЕРВОГО ДОКУМЕНТА\nкандидата технических наук" :
                        "ДРУГАЯ ФОРМУЛИРОВКА ТЕМЫ\nкандидата технических наук", "")), "");
        var card = new ExtractDocumentsService(reader).extract(List.of(
                new Input("a.pdf", "DISSERTATION", new byte[]{1}), new Input("b.pdf", "ABSTRACT", new byte[]{2})));
        assertThat(card.conflicts().get("title")).hasSize(2);
        var doc = card.documents().getFirst();
        assertThat(doc.fields().get("workplace").status()).isEqualTo("не найдено");
        var evidence = doc.fields().get("title").values().getFirst();
        String text = reader.read(new byte[]{1}).pages().getFirst().text();
        assertThat(text.substring(evidence.start(), evidence.end())).isEqualTo(evidence.quote());
        assertThat(evidence.page()).isEqualTo(1);
    }

    @Test void unreadableAndScannedFilesAreNotReportedAsMissing() throws Exception {
        var service = new ExtractDocumentsService(new PdfDocumentReader(new TesseractOcr("")));
        byte[] blank;
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(output); blank = output.toByteArray();
        }
        var card = service.extract(List.of(new Input("broken.pdf", "ABSTRACT", new byte[]{0}),
                new Input("scan.pdf", "ABSTRACT", blank)));
        assertThat(card.documents().getFirst().status()).isEqualTo("UNREADABLE");
        assertThat(card.documents().get(1).status()).isEqualTo("PARTIAL");
        for (var doc : card.documents()) {
            assertThat(doc.reasons()).isNotEmpty();
            assertThat(doc.fields().values()).allMatch(f -> f.status().equals("требуется ручная проверка"));
        }
    }

    @Test void keepsSeparateReviewRangesAndOriginalPageNumbers() {
        ReadDocument reader = bytes -> new ReadDocument.Result(List.of(
                new ReadDocument.Page(1, "Замечания первого автора", ""),
                new ReadDocument.Page(2, "Замечания второго автора", "")), "");
        var service = new ExtractDocumentsService(reader);
        var card = service.extract(List.of(new Input("reviews.pdf", "ABSTRACT_REVIEW", new byte[]{1}, 1, 1),
                new Input("reviews.pdf", "ABSTRACT_REVIEW", new byte[]{1}, 2, 2)));
        assertThat(card.documents().getFirst().fields().get("remarks").values()).hasSize(1);
        assertThat(card.documents().get(1).fields().get("remarks").values().getFirst().page()).isEqualTo(2);
        assertThat(card.documents().get(1).fields().get("remarks").values().getFirst().quote()).contains("второго");
    }
}
