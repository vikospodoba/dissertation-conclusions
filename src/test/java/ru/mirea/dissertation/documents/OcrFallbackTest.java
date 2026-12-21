package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.infrastructure.PdfDocumentReader;
import ru.mirea.dissertation.documents.infrastructure.TesseractOcr;

class OcrFallbackTest {
    @Test void scannedPageUsesOcrAndKeepsItsProvenance() throws Exception {
        var ocr = new TesseractOcr("test-engine") {
            @Override public Result recognize(BufferedImage image) {
                assertThat(image.getWidth()).isGreaterThan(2000);
                return new Result("Тюренков Евгений Сергеевич\nкандидата технических наук", "");
            }
        };
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(bytes);
            var result = new PdfDocumentReader(ocr).read(bytes.toByteArray());
            assertThat(result.pages().getFirst().method()).isEqualTo("OCR_TESSERACT");
            assertThat(result.pages().getFirst().text()).contains("Тюренков");
            assertThat(result.pages().getFirst().issue()).isEmpty();
        }
    }

    @Test void missingExecutableProducesActionableReason() {
        var result = new TesseractOcr("missing-tesseract-executable")
                .recognize(new BufferedImage(10, 10, BufferedImage.TYPE_BYTE_GRAY));
        assertThat(result.issue()).contains("OCR недоступен");
        assertThat(result.text()).isEmpty();
    }

    @Test void disabledOcrKeepsThePageForReviewWithoutCallingTheEngine() throws Exception {
        var ocr = new TesseractOcr("") {
            @Override public Result recognize(BufferedImage image) { throw new AssertionError("Disabled engine called"); }
        };
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage()); pdf.save(bytes);
            var page = new PdfDocumentReader(ocr).read(bytes.toByteArray()).pages().getFirst();
            assertThat(page.number()).isEqualTo(1);
            assertThat(page.method()).isEqualTo("NONE");
            assertThat(page.issue()).contains("OCR не настроен");
        }
    }
}
