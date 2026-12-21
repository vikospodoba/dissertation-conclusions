package ru.mirea.dissertation.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.junit.jupiter.api.Test;
import ru.mirea.dissertation.documents.infrastructure.PdfDocumentReader;
import ru.mirea.dissertation.documents.infrastructure.TesseractOcr;

class PdfDocumentReaderTest {
    @Test void recognizesFullPageScanEvenWhenItAlreadyHasReadableOcrText() throws Exception {
        var ocr = configuredOcr();
        var page = new PdfDocumentReader(ocr).read(pdf(true, false, true)).pages().getFirst();
        assertThat(page.method()).isEqualTo("OCR_TESSERACT");
        assertThat(page.text()).isEqualTo("Fresh recognized text from the visible page");
        assertThat(page.issue()).isEmpty();
        verify(ocr).recognize(any());
    }

    @Test void preservesNativeTextAndDoesNotOcrASmallLogo() throws Exception {
        var ocr = configuredOcr();
        var page = new PdfDocumentReader(ocr).read(pdf(false, true, false)).pages().getFirst();
        assertThat(page.method()).isEqualTo("PDF_TEXT");
        assertThat(page.text()).contains("Original embedded text with more than twenty five letters");
        verify(ocr, never()).recognize(any());
    }

    @Test void reportsWhyAScanWithExistingTextStillNeedsOcrWhenItIsNotConfigured() throws Exception {
        var page = new PdfDocumentReader(new TesseractOcr("")).read(pdf(true, false, true)).pages().getFirst();
        assertThat(page.issue()).contains("полноразмерный скан", "OCR не настроен");
        assertThat(page.text()).contains("Original embedded text");
    }

    @Test void doesNotCarryTheScanFlagToTheNextNativePage() throws Exception {
        var ocr = configuredOcr();
        var pages = new PdfDocumentReader(ocr).read(pdf(true, false, true, true)).pages();
        assertThat(pages).extracting(page -> page.method()).containsExactly("OCR_TESSERACT", "PDF_TEXT");
        verify(ocr, times(1)).recognize(any());
    }

    private static TesseractOcr configuredOcr() {
        var ocr = mock(TesseractOcr.class);
        when(ocr.isConfigured()).thenReturn(true);
        when(ocr.method()).thenReturn("OCR_TESSERACT");
        when(ocr.recognize(any())).thenReturn(new TesseractOcr.Result("Fresh recognized text from the visible page", ""));
        return ocr;
    }

    private static byte[] pdf(boolean fullScan, boolean logo, boolean hiddenText) throws Exception {
        return pdf(fullScan, logo, hiddenText, false);
    }

    private static byte[] pdf(boolean fullScan, boolean logo, boolean hiddenText, boolean nativeSecondPage) throws Exception {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var page = new PDPage(PDRectangle.A4); pdf.addPage(page);
            try (var content = new PDPageContentStream(pdf, page)) {
                if (fullScan || logo) {
                    var image = LosslessFactory.createFromImage(pdf, new BufferedImage(20, 20, BufferedImage.TYPE_BYTE_GRAY));
                    content.drawImage(image, 0, 0, fullScan ? page.getCropBox().getWidth() : 40,
                            fullScan ? page.getCropBox().getHeight() : 40);
                }
                writeText(content, hiddenText);
            }
            if (nativeSecondPage) {
                var second = new PDPage(PDRectangle.A4); pdf.addPage(second);
                try (var content = new PDPageContentStream(pdf, second)) { writeText(content, false); }
            }
            pdf.save(output); return output.toByteArray();
        }
    }

    private static void writeText(PDPageContentStream content, boolean hidden) throws Exception {
        content.beginText(); content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
        if (hidden) content.setRenderingMode(RenderingMode.NEITHER);
        content.newLineAtOffset(30, 500);
        content.showText("Original embedded text with more than twenty five letters"); content.endText();
    }
}
