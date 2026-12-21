package ru.mirea.dissertation.documents.api.http;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments;

@RestController
@RequestMapping("/api/v1/document-extractions")
public class DocumentExtractionController {
    private final ExtractDocuments extraction;
    public DocumentExtractionController(ExtractDocuments extraction) { this.extraction = extraction; }

    @PostMapping(value = "/bundle", consumes = "multipart/form-data")
    public CardResponse extractBundle(@RequestPart("files") List<MultipartFile> files,
                                      @RequestPart("manifest") BundleRequest manifest) throws IOException {
        try { return CardResponse.from(extraction.extract(inputs(files, manifest))); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
    }

    static List<ExtractDocuments.Input> inputs(List<MultipartFile> files, BundleRequest manifest) throws IOException {
        if (files.isEmpty() || files.size() > 40 || manifest.documents() == null
                || manifest.documents().isEmpty() || manifest.documents().size() > 40)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Нужно от 1 до 40 файлов и документов");
        var usedFiles = new java.util.HashSet<Integer>();
        var inputs = new ArrayList<ExtractDocuments.Input>();
        for (var entry : manifest.documents()) {
            if (entry == null || entry.fileIndex() == null || entry.fileIndex() < 0 || entry.fileIndex() >= files.size())
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный fileIndex в manifest");
            usedFiles.add(entry.fileIndex());
            var file = files.get(entry.fileIndex());
            inputs.add(new ExtractDocuments.Input(file.getOriginalFilename(), entry.kind(), file.getBytes(),
                    entry.fromPage() == null ? 1 : entry.fromPage(), entry.toPage() == null ? 1000 : entry.toPage(),
                    entry.ocr() == null ? null : entry.ocr().toSupplement()));
        }
        if (usedFiles.size() != files.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Каждый загруженный файл должен быть указан в manifest");
        return List.copyOf(inputs);
    }

    public record BundleRequest(List<BundleEntry> documents) {}
    public record BundleEntry(Integer fileIndex, String kind, Integer fromPage, Integer toPage,
                              OcrFilesImportController.OcrFilesRequest ocr) {}

    @PostMapping(consumes = "multipart/form-data")
    public CardResponse extract(@RequestParam("files") List<MultipartFile> files,
                                @RequestParam("kinds") List<String> kinds,
                                @RequestParam(value = "fromPages", required = false) List<Integer> fromPages,
                                @RequestParam(value = "toPages", required = false) List<Integer> toPages) throws IOException {
        if (files.size() != kinds.size()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Для каждого файла нужен kind в том же порядке");
        if ((fromPages != null && fromPages.size() != files.size()) || (toPages != null && toPages.size() != files.size()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Число диапазонов должно совпадать с числом файлов");
        var inputs = new ArrayList<ExtractDocuments.Input>();
        for (int i = 0; i < files.size(); i++) {
            var file = files.get(i);
            inputs.add(new ExtractDocuments.Input(file.getOriginalFilename(), kinds.get(i), file.getBytes(),
                    fromPages == null ? 1 : fromPages.get(i), toPages == null ? 1000 : toPages.get(i)));
        }
        try { return CardResponse.from(extraction.extract(inputs)); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
    }

    public record EvidenceResponse(String value, int page, String quote, int start, int end, String method) {}
    public record RemarkResponse(String id, int number, String status, String text, List<EvidenceResponse> sources) {}
    public record FieldResponse(String status, List<EvidenceResponse> values) {}
    public record PageResponse(int number, String text, String issue, String method) {}
    public record ParticipantResponse(String id, String role, String status, Map<String, FieldResponse> fields) {}
    public record CandidateResponse(String documentId, String field, int evidenceIndex, String value, String normalized) {}
    public record CanonicalFieldResponse(String status, String suggestedValue, String ruleVersion, List<CandidateResponse> candidates) {}
    public record DocumentResponse(String id, String filename, String sha256, String kind, String status,
                                   boolean manualReview, List<String> reasons, Map<String, FieldResponse> fields,
                                   List<PageResponse> pages, List<ParticipantResponse> participants, List<RemarkResponse> remarks) {}
    public record CardResponse(String status, List<DocumentResponse> documents, Map<String, List<String>> conflicts,
                               Map<String, CanonicalFieldResponse> canonicalFields) {
        private static Map<String, FieldResponse> fields(Map<String, ExtractDocuments.Field> source) {
            var result = new java.util.LinkedHashMap<String, FieldResponse>();
            source.forEach((key, f) -> result.put(key, new FieldResponse(f.status(), f.values().stream()
                    .map(v -> new EvidenceResponse(v.value(), v.page(), v.quote(), v.start(), v.end(), v.method())).toList())));
            return result;
        }
        static CardResponse from(ExtractDocuments.Card card) {
            var canonical = new java.util.LinkedHashMap<String, CanonicalFieldResponse>();
            card.canonicalFields().forEach((key, field) -> canonical.put(key, new CanonicalFieldResponse(field.status(),
                    field.suggestedValue(), field.ruleVersion(), field.candidates().stream().map(c ->
                    new CandidateResponse(c.documentId(), c.field(), c.evidenceIndex(), c.value(), c.normalized())).toList())));
            return new CardResponse(card.status(), card.documents().stream().map(d -> {
                return new DocumentResponse(d.id(), d.filename(), d.sha256(), d.kind(), d.status(), d.manualReview(), d.reasons(), fields(d.fields()),
                        d.pages().stream().map(p -> new PageResponse(p.number(), p.text(), p.issue(), p.method())).toList(),
                        d.participants().stream().map(p -> new ParticipantResponse(p.id(), p.role(), p.status(), fields(p.fields()))).toList(),
                        d.remarks().stream().map(remark -> new RemarkResponse(remark.id(), remark.number(), remark.status(), remark.text(),
                                remark.sources().stream().map(source -> new EvidenceResponse(source.value(), source.page(), source.quote(),
                                        source.start(), source.end(), source.method())).toList())).toList());
            }).toList(), card.conflicts(), canonical);
        }
    }
}
