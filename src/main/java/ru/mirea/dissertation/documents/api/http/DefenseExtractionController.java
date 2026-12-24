package ru.mirea.dissertation.documents.api.http;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.dissertation.documents.application.api.DefenseExtractions;
import ru.mirea.dissertation.documents.application.api.PreviewDefenseDocument;
import ru.mirea.dissertation.documents.application.api.PreviewUnavailableException;

@RestController
@RequestMapping("/api/v1/defenses/{defenseId}/document-extractions")
public class DefenseExtractionController {
    private final DefenseExtractions extractions;
    private final PreviewDefenseDocument preview;
    private final ru.mirea.dissertation.documents.application.api.CardCorrections corrections;
    public DefenseExtractionController(DefenseExtractions extractions, PreviewDefenseDocument preview, ru.mirea.dissertation.documents.application.api.CardCorrections corrections) {
        this.extractions = extractions;
        this.preview = preview;
        this.corrections = corrections;
    }

    @PostMapping(consumes = "multipart/form-data")
    public ResponseEntity<SnapshotResponse> save(@PathVariable UUID defenseId,
            @RequestPart("files") List<MultipartFile> files,
            @RequestPart("manifest") DocumentExtractionController.BundleRequest manifest) throws IOException {
        try {
            var result = extractions.save(defenseId, DocumentExtractionController.inputs(files, manifest));
            return ResponseEntity.created(URI.create("/api/v1/defenses/" + defenseId + "/document-extractions/" + result.id()))
                    .body(SnapshotResponse.from(result));
        } catch (NoSuchElementException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage()); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
    }
    @GetMapping
    public ResponseEntity<SnapshotResponse> latest(@PathVariable UUID defenseId) {
        return extractions.latest(defenseId).map(s -> ResponseEntity.ok(SnapshotResponse.from(s)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
    @PostMapping("/{snapshotId}/reanalyze")
    public SnapshotResponse reanalyze(@PathVariable UUID defenseId,@PathVariable UUID snapshotId,@RequestBody ReanalyzeRequest request) {
        try {
            var result = extractions.reanalyze(defenseId,snapshotId,request.requestKey());
            corrections.inheritReanalysis(defenseId,snapshotId,result.id());
            return SnapshotResponse.from(result);
        }
        catch(NoSuchElementException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,e.getMessage());}
        catch(ru.mirea.dissertation.documents.application.api.StaleDocumentSet|IllegalStateException e){throw new ResponseStatusException(HttpStatus.CONFLICT,e.getMessage());}
        catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,e.getMessage());}
    }
    record ReanalyzeRequest(UUID requestKey) {}
    @GetMapping("/{snapshotId}")
    public ResponseEntity<SnapshotResponse> find(@PathVariable UUID defenseId, @PathVariable UUID snapshotId) {
        return extractions.find(defenseId, snapshotId).map(s -> ResponseEntity.ok(SnapshotResponse.from(s)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
    @GetMapping("/{snapshotId}/documents/{documentId}/original")
    public ResponseEntity<byte[]> original(@PathVariable UUID defenseId, @PathVariable UUID snapshotId,
                                           @PathVariable String documentId) {
        return extractions.original(defenseId, snapshotId, documentId).map(original -> ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(original.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(original.content()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
    @GetMapping("/{snapshotId}/documents/{documentId}/pages/{page}/image")
    public ResponseEntity<byte[]> pageImage(@PathVariable UUID defenseId, @PathVariable UUID snapshotId,
                                           @PathVariable String documentId, @PathVariable int page) {
        try {
            return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                    .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300")
                    .header("X-Content-Type-Options", "nosniff")
                    .body(preview.png(defenseId, snapshotId, documentId, page));
        } catch (NoSuchElementException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage()); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
        catch (PreviewUnavailableException e) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage()); }
    }

    public record SnapshotResponse(UUID id, UUID defenseId, int version, Instant createdAt, String schemaVersion,
                                   DocumentExtractionController.CardResponse card) {
        static SnapshotResponse from(DefenseExtractions.Snapshot snapshot) {
            return new SnapshotResponse(snapshot.id(), snapshot.defenseId(), snapshot.version(), snapshot.createdAt(),
                    snapshot.schemaVersion(), DocumentExtractionController.CardResponse.from(snapshot.card()));
        }
    }
}
