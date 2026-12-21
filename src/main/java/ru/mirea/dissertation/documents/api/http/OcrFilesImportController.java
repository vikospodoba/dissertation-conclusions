package ru.mirea.dissertation.documents.api.http;

import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;

@RestController
public class OcrFilesImportController {
    private final ExtractDocuments extraction;
    public OcrFilesImportController(ExtractDocuments extraction) { this.extraction = extraction; }

    @PostMapping(value = "/api/v1/document-extractions/ocrfiles", consumes = "multipart/form-data")
    public DocumentExtractionController.CardResponse extract(@RequestPart("file") MultipartFile file,
            @RequestParam("kind") String kind, @RequestPart("ocr") OcrFilesRequest ocr,
            @RequestParam(defaultValue = "1") int fromPage,
            @RequestParam(defaultValue = "1000") int toPage) throws IOException {
        var supplement = ocr.toSupplement();
        try {
            return DocumentExtractionController.CardResponse.from(extraction.extract(List.of(
                    new ExtractDocuments.Input(file.getOriginalFilename(), kind, file.getBytes(), fromPage, toPage, supplement))));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    public record PageRequest(int pageNumber, String text) {}
    public record OcrFilesRequest(String filename, int totalPages, String fullText,
                                  List<PageRequest> pages, String sourceSha256) {
        ExtractDocuments.OcrSupplement toSupplement() {
            if (filename == null || pages == null || pages.isEmpty() || totalPages < 1 || totalPages > 1000
                    || pages.stream().anyMatch(p -> p == null || p.text() == null))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужны filename, totalPages и непустой pages[] с pageNumber и text");
            return new ExtractDocuments.OcrSupplement(filename, totalPages, sourceSha256,
                    pages.stream().map(p -> new ExtractDocuments.OcrPage(p.pageNumber(), p.text())).toList());
        }
    }
}
