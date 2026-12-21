package ru.mirea.dissertation.documents.infrastructure;

import java.io.IOException;
import java.util.ArrayList;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.ImageType;
import org.springframework.stereotype.Component;
import ru.mirea.dissertation.documents.application.port.ReadDocument;

@Component
public class PdfDocumentReader implements ReadDocument {
    private final PageOcr ocr;
    public PdfDocumentReader(PageOcr ocr) { this.ocr = ocr; }
    @Override public Result read(byte[] content) {
        if (content.length >= 4 && content[0] == 'P' && content[1] == 'K') return DocxDocumentReader.read(content);
        try (PDDocument pdf = Loader.loadPDF(content)) {
            if (!pdf.getCurrentAccessPermission().canExtractContent()) {
                return new Result(java.util.List.of(), "PDF запрещает извлечение текста");
            }
            if (pdf.getNumberOfPages() > 1000) {
                return new Result(java.util.List.of(), "Превышен предел 1000 страниц");
            }
            var pages = new ArrayList<Page>();
            var stripper = new RasterAwareTextStripper();
            var renderer = new PDFRenderer(pdf);
            stripper.setSortByPosition(true);
            for (int i = 1; i <= pdf.getNumberOfPages(); i++) {
                if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Обработка прервана");
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                String text = stripper.getText(pdf);
                long letters = text.chars().filter(Character::isLetter).count();
                boolean existingScan = stripper.hasScanBackground();
                String issue = existingScan ? "Страница содержит полноразмерный скан; встроенный текст требует повторного OCR"
                        : letters < 25 || text.indexOf('\uFFFD') >= 0
                        ? "Нет достаточного читаемого текстового слоя; нужен OCR или ручная проверка" : "";
                if (!issue.isEmpty()) {
                    if (!ocr.isConfigured()) {
                        pages.add(new Page(i, text, (existingScan ? issue + "; " : "")
                                + "OCR не настроен: задайте documents.ocr.executable", existingScan ? "PDF_TEXT" : "NONE"));
                        continue;
                    }
                    var box = pdf.getPage(i - 1).getCropBox();
                    if (box.getWidth() * box.getHeight() * (300.0 / 72) * (300.0 / 72) > 25_000_000) {
                        pages.add(new Page(i, text, "Слишком большая страница для OCR (предел 25 Мп)", "NONE"));
                        continue;
                    }
                    var image = renderer.renderImageWithDPI(i - 1, 300, ImageType.GRAY);
                    try {
                        var recognized = ocr.recognize(image);
                        pages.add(new Page(i, recognized.text(), recognized.issue(), ocr.method()));
                    } finally { image.flush(); }
                } else {
                    pages.add(new Page(i, text, "", "PDF_TEXT"));
                }
            }
            return new Result(pages, "");
        } catch (IOException | IllegalArgumentException e) {
            return new Result(java.util.List.of(), "PDF не прочитан: " + e.getClass().getSimpleName());
        }
    }
}
