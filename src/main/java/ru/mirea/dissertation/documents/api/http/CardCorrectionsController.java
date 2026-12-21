package ru.mirea.dissertation.documents.api.http;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import ru.mirea.dissertation.documents.application.api.CardCorrectionConflict;
import ru.mirea.dissertation.documents.application.api.CardCorrections;

@RestController
@RequestMapping("/api/v1/defenses/{defenseId}/document-extractions/{snapshotId}/corrections")
final class CardCorrectionsController {
    private final CardCorrections corrections;
    CardCorrectionsController(CardCorrections corrections) { this.corrections = corrections; }

    @GetMapping
    ResponseEntity<ReviewResponse> find(@PathVariable UUID defenseId, @PathVariable UUID snapshotId) {
        try { return ResponseEntity.ok().header("Cache-Control", "no-store").body(ReviewResponse.from(corrections.find(defenseId, snapshotId))); }
        catch (NoSuchElementException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage()); }
    }

    @PutMapping
    ResponseEntity<?> save(@PathVariable UUID defenseId, @PathVariable UUID snapshotId, @RequestBody SaveRequest request) {
        try {
            if (request.expectedRevision() == null || request.changes() == null)
                throw new IllegalArgumentException("Укажите версию правок и изменения");
            var changes = request.changes().stream().map(change -> {
                if (change == null) throw new IllegalArgumentException("Пустое изменение");
                return new CardCorrections.Change(change.fieldKey(), change.operation(), change.value());
            }).toList();
            return ResponseEntity.ok().header("Cache-Control", "no-store")
                    .body(ReviewResponse.from(corrections.save(defenseId, snapshotId, request.expectedRevision(), changes, request.comment(), request.actor() == null || request.actor().isBlank() ? "LOCAL_USER" : request.actor())));
        } catch (CardCorrectionConflict e) {
            var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
            problem.setProperty("currentRevision", e.currentRevision());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
        } catch (NoSuchElementException e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage()); }
        catch (IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage()); }
    }

    record SaveRequest(Integer expectedRevision, List<ChangeRequest> changes, String comment, String actor) {}
    record ChangeRequest(String fieldKey, String operation, String value) {}
    record ChangeResponse(String fieldKey, String previousOverride, String value, String operation) {}
    record RevisionResponse(int revision, Instant savedAt, String actor, String comment, List<ChangeResponse> changes, CardCorrections.InheritedFrom inheritedFrom) {}
    record ReviewResponse(UUID defenseId, UUID snapshotId, int revision, Map<String, String> originalValues,
                          Map<String, String> values, List<RevisionResponse> history) {
        static ReviewResponse from(CardCorrections.Result result) {
            return new ReviewResponse(result.defenseId(), result.snapshotId(), result.revision(), result.originalValues(),
                    result.values(), result.history().stream().map(revision -> new RevisionResponse(revision.revision(),
                            revision.savedAt(), revision.actor(), revision.comment(), revision.changes().stream().map(change ->
                            new ChangeResponse(change.fieldKey(), change.previousOverride(), change.value(), change.operation())).toList(), revision.inheritedFrom())).toList());
        }
    }
}
