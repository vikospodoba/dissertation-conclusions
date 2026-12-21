package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Input;
import ru.mirea.dissertation.documents.application.port.ReadDocument;
import ru.mirea.dissertation.documents.application.usecase.ExtractDocumentsService;

class ReviewRemarkExtractionTest {
    @Test void preservesGroupedSourcesAndDoesNotCarryRemarksIntoAnotherReviewRange() {
        var pages = List.of(new ReadDocument.Page(4, "Замечания:\n1. Начало замечания.", "", "PDF_TEXT"),
                new ReadDocument.Page(5, "Продолжение замечания.\n2. Сравнение.\nЗаключение\nПоложительная оценка.", "", "OCR_TESSERACT"));
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var service = new ExtractDocumentsService(bytes -> { reads.incrementAndGet(); return new ReadDocument.Result(pages, ""); });
        var card = service.extract(List.of(new Input("reviews.pdf", "OPPONENT_REVIEW", new byte[]{1}, 4, 5),
                new Input("reviews.pdf", "OPPONENT_REVIEW", new byte[]{1}, 5, 5)));
        var first = card.documents().getFirst();
        assertThat(first.remarks()).hasSize(2);
        assertThat(first.remarks().getFirst().sources()).extracting(source -> source.page()).containsExactly(4, 5);
        assertThat(first.remarks().getFirst().sources()).extracting(source -> source.method()).containsExactly("PDF_TEXT", "OCR_TESSERACT");
        assertThat(first.remarks().getFirst().text()).isEqualTo("1. Начало замечания. Продолжение замечания.");
        assertThat(first.fields().get("remarks").values()).hasSize(3);
        assertThat(card.documents().get(1).remarks()).isEmpty();
        assertThat(reads.get()).isEqualTo(1);
        for (var remark : first.remarks()) for (var source : remark.sources()) {
            String pageText = pages.stream().filter(page -> page.number() == source.page()).findFirst().orElseThrow().text();
            assertThat(pageText.substring(source.start(), source.end())).isEqualTo(source.quote());
        }
    }
}
