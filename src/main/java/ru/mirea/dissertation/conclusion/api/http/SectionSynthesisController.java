package ru.mirea.dissertation.conclusion.api.http;

import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis;
import ru.mirea.dissertation.conclusion.application.api.ProjectConflict;

@RestController
@RequestMapping("/api/v1/defenses/{defenseId}/conclusion-project/semantic-jobs")
final class SectionSynthesisController {
    private final SectionSynthesis synthesis;
    SectionSynthesisController(SectionSynthesis synthesis) { this.synthesis = synthesis; }
    @GetMapping("/model") Object model() { return synthesis.modelStatus(); }
    @GetMapping Object list(@PathVariable UUID defenseId) { return synthesis.list(defenseId); }
    @GetMapping("/preview.docx") ResponseEntity<byte[]> preview(@PathVariable UUID defenseId, @RequestParam int expectedVersion) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"semantic-preview-v" + expectedVersion + ".docx\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .body(synthesis.previewDocx(defenseId, expectedVersion));
    }
    @GetMapping("/{jobId}") Object find(@PathVariable UUID defenseId, @PathVariable UUID jobId) { return synthesis.find(defenseId, jobId); }
    @PostMapping ResponseEntity<?> enqueue(@PathVariable UUID defenseId, @RequestBody StartRequest r) {
        if (r.expectedVersion() == null || r.requestKey() == null) throw new IllegalArgumentException("Нужны редакция и ключ запроса");
        return ResponseEntity.accepted().body(synthesis.enqueue(defenseId, r.requestKey(), r.sectionId(), r.expectedVersion(), r.actor(), r.reason()));
    }
    @PostMapping("/{jobId}/retry") Object retry(@PathVariable UUID defenseId, @PathVariable UUID jobId) { return synthesis.retry(defenseId, jobId); }
    @PostMapping("/{jobId}/apply") Object apply(@PathVariable UUID defenseId, @PathVariable UUID jobId, @RequestBody ApplyRequest r) { return synthesis.apply(defenseId, jobId, r.actor(), r.reason(), r.replaceManual()); }
    @ExceptionHandler(NoSuchElementException.class) ProblemDetail missing(NoSuchElementException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage()); }
    @ExceptionHandler({ProjectConflict.class, IllegalStateException.class}) ProblemDetail conflict(RuntimeException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage()); }
    @ExceptionHandler({IllegalArgumentException.class, NullPointerException.class}) ProblemDetail invalid(RuntimeException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage() == null ? "Проверьте параметры генерации" : e.getMessage()); }
    record StartRequest(UUID requestKey, String sectionId, Integer expectedVersion, String actor, String reason) {}
    record ApplyRequest(String actor, String reason, boolean replaceManual) {}
}
