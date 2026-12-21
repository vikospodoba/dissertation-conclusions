package ru.mirea.dissertation.conclusion.api.http;

import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;
import ru.mirea.dissertation.conclusion.application.api.ProjectConflict;

@RestController
@RequestMapping("/api/v1/defenses/{defenseId}/conclusion-project")
final class ConclusionProjectController {
    private final ConclusionProjects projects;
    ConclusionProjectController(ConclusionProjects projects) { this.projects = projects; }
    @GetMapping Object current(@PathVariable UUID defenseId) { return projects.current(defenseId); }
    @GetMapping("/versions/{version}") Object version(@PathVariable UUID defenseId, @PathVariable int version) { return projects.version(defenseId, version); }
    @GetMapping("/versions/{version}/card.json") ResponseEntity<?> card(@PathVariable UUID defenseId, @PathVariable int version) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"defense-" + defenseId + "-project-v" + version + ".json\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(projects.exportCard(defenseId, version));
    }
    @GetMapping("/history") Object history(@PathVariable UUID defenseId) { return projects.history(defenseId); }
    @PostMapping("/generate") Object generate(@PathVariable UUID defenseId, @RequestBody GenerateRequest request) {
        if (request.snapshotId() == null || request.expectedVersion() == null) throw new IllegalArgumentException("Укажите карточку и текущую редакцию проекта");
        return projects.generate(defenseId, request.snapshotId(), request.expectedVersion(), request.actor(), request.reason());
    }
    @PutMapping Object save(@PathVariable UUID defenseId, @RequestBody SaveRequest r) {
        if (r.expectedVersion() == null || r.facts() == null || r.sections() == null || r.publications() == null || r.specialtyMappings() == null || r.policy() == null || r.meeting() == null) throw new IllegalArgumentException("Неполный проект");
        var savedProject = projects.current(defenseId); var savedPolicy = savedProject.policy();
        var publicationRules = r.policy().publicationRules() == null ? savedPolicy.publicationRules()
                : r.policy().publicationRules().stream().map(p -> new ConclusionProjects.PublicationRule(p.id(), p.label(), p.categories(), p.minimum(), p.applicability(), p.applicabilityReason(), p.basis())).toList();
        return projects.save(defenseId, new ConclusionProjects.Edit(r.expectedVersion(), r.actor(), r.reason(),
                r.facts().stream().map(f -> new ConclusionProjects.FactEdit(f.key(), f.value(), f.confirmed())).toList(),
                r.sections().stream().map(s -> new ConclusionProjects.SectionEdit(s.id(), s.text(), s.confirmed(), s.bases(), s.claims() == null ? null
                        : s.claims().stream().map(c -> new ConclusionProjects.ClaimEdit(c.id(), c.text(), c.confirmed(), c.bases())).toList())).toList(),
                r.publications().stream().map(p -> new ConclusionProjects.Publication(p.id(), p.citation(), p.category(), p.sourceKey(), p.verified())).toList(),
                r.specialtyMappings().stream().map(m -> {
                    if (m.passportSourceKey() == null) {
                        var matches = savedProject.specialtyMappings().stream().filter(old -> Objects.equals(old.sourceKey(), m.sourceKey())
                                && Objects.equals(old.statement(), m.statement()) && Objects.equals(old.passportPoint(), m.passportPoint())).toList();
                        if (matches.size() == 1) return matches.getFirst();
                    }
                    return new ConclusionProjects.Mapping(m.statement(), m.sourceKey(), m.passportPoint(), m.passportSourceKey(), m.sourceValue(), m.sourceFingerprint(), m.passportFingerprint(), m.confirmed());
                }).toList(),
                new ConclusionProjects.Policy("", r.policy().minimumPublications(), r.policy().quorumNumerator(), r.policy().quorumDenominator(), r.policy().voteNumerator(), r.policy().voteDenominator(), r.policy().confirmed(), r.policy().basis(), publicationRules,
                        r.policy().publicationListComplete() == null ? savedPolicy.publicationListComplete() : r.policy().publicationListComplete(), savedPolicy.registryVersion()),
                new ConclusionProjects.Meeting(r.meeting().members().stream().map(m -> new ConclusionProjects.Member(m.name(), m.present())).toList(),
                        r.meeting().forVotes(), r.meeting().againstVotes(), r.meeting().invalidVotes(), r.meeting().rosterConfirmed(), r.meeting().openVoteConfirmed(), r.meeting().remarks(), r.meeting().responses())));
    }
    @PostMapping("/transition") Object transition(@PathVariable UUID defenseId, @RequestBody TransitionRequest r) {
        if (r.expectedVersion() == null) throw new IllegalArgumentException("Укажите редакцию проекта");
        return projects.transition(defenseId, r.expectedVersion(), r.action(), r.actor(), r.reason());
    }
    @PostMapping(value="/offline-acceptance", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    Object acceptOffline(@PathVariable UUID defenseId, @RequestPart("file") org.springframework.web.multipart.MultipartFile file,
                         @RequestParam int expectedVersion, @RequestParam String actor, @RequestParam String reason,
                         @RequestParam boolean confirmed) throws java.io.IOException {
        if (file.getSize() > 5 * 1024 * 1024) throw new IllegalArgumentException("DOCX должен быть не больше 5 МБ");
        return projects.acceptOffline(defenseId, expectedVersion, actor, reason, file.getOriginalFilename(), file.getBytes(), confirmed);
    }
    @GetMapping("/checks") Object checks(@PathVariable UUID defenseId) { return projects.checks(defenseId); }
    @GetMapping("/check-report") Object checkReport(@PathVariable UUID defenseId, @RequestParam int expectedVersion) {
        return projects.checkReport(defenseId, expectedVersion);
    }
    @GetMapping("/mapping-suggestions") Object mappingSuggestions(@PathVariable UUID defenseId, @RequestParam int expectedVersion,
                                                                  @RequestParam(required=false) String passportDocumentId) {
        return projects.mappingSuggestions(defenseId, expectedVersion, passportDocumentId);
    }
    @PostMapping("/sections/{sectionId}/prepare") Object prepare(@PathVariable UUID defenseId, @PathVariable String sectionId, @RequestBody PrepareRequest r) {
        if (r.expectedVersion() == null) throw new IllegalArgumentException("Укажите текущую редакцию проекта");
        return projects.prepareSection(defenseId, sectionId, r.expectedVersion(), r.actor(), r.reason(), r.replaceManual());
    }
    @PostMapping("/segment-text") Object segment(@RequestBody TranscriptRequest r) { return projects.segmentText(r.text()); }
    @PostMapping("/template") Object template(@PathVariable UUID defenseId, @RequestBody TemplateRequest r) {
        if (r.expectedVersion() == null || r.templateId() == null) throw new IllegalArgumentException("Укажите шаблон и редакцию проекта");
        return projects.selectTemplate(defenseId, r.templateId(), r.expectedVersion(), r.actor(), r.reason());
    }
    @PostMapping("/registry") Object registry(@PathVariable UUID defenseId,@RequestBody RegistryRequest r){
        if(r.expectedVersion()==null||r.registryId()==null)throw new IllegalArgumentException("Укажите реестр и редакцию проекта");
        return projects.selectRegistry(defenseId,r.registryId(),r.expectedVersion(),r.actor(),r.reason());
    }
    @PostMapping("/registry/detach") Object detachRegistry(@PathVariable UUID defenseId,@RequestBody TransitionRequest r){
        if(r.expectedVersion()==null)throw new IllegalArgumentException("Укажите редакцию проекта");
        return projects.detachRegistry(defenseId,r.expectedVersion(),r.actor(),r.reason());
    }
    @PostMapping("/transcript-comparison") Object transcript(@PathVariable UUID defenseId, @RequestBody TranscriptRequest r) { return projects.compareTranscript(defenseId, r.text()); }
    @GetMapping("/transcript-comparison") Object transcriptReports(@PathVariable UUID defenseId) { return projects.transcriptReports(defenseId); }
    @GetMapping("/transcript-comparison/{reportId}/source") ResponseEntity<String> transcriptSource(@PathVariable UUID defenseId, @PathVariable UUID reportId) {
        return ResponseEntity.ok().contentType(new MediaType("text", "plain", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"transcript-"+defenseId+"-"+reportId+".txt\"")
                .header(HttpHeaders.CACHE_CONTROL,"no-store").body(projects.transcriptSource(defenseId,reportId));
    }
    @GetMapping("/versions/{version}/document.docx") ResponseEntity<byte[]> docx(@PathVariable UUID defenseId, @PathVariable int version) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"conclusion-" + defenseId + "-v" + version + ".docx\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document")).body(projects.docx(defenseId, version));
    }
    @ExceptionHandler(NoSuchElementException.class) ProblemDetail missing(NoSuchElementException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage()); }
    @ExceptionHandler({ProjectConflict.class, IllegalStateException.class}) ProblemDetail conflict(RuntimeException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage()); }
    @ExceptionHandler({IllegalArgumentException.class, NullPointerException.class}) ProblemDetail invalid(RuntimeException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage() == null ? "Проверьте заполнение проекта" : e.getMessage()); }
    record GenerateRequest(UUID snapshotId, Integer expectedVersion, String actor, String reason) {}
    record TransitionRequest(Integer expectedVersion, String action, String actor, String reason) {}
    record TranscriptRequest(String text) {}
    record TemplateRequest(UUID templateId, Integer expectedVersion, String actor, String reason) {}
    record RegistryRequest(UUID registryId,Integer expectedVersion,String actor,String reason){}
    record FactRequest(String key, String value, boolean confirmed) {}
    record ClaimRequest(String id, String text, boolean confirmed, List<String> bases) {}
    record SectionRequest(String id, String text, boolean confirmed, List<String> bases, List<ClaimRequest> claims) {}
    record PrepareRequest(Integer expectedVersion, String actor, String reason, boolean replaceManual) {}
    record PublicationRequest(String id, String citation, String category, String sourceKey, boolean verified) {}
    record MappingRequest(String statement, String sourceKey, String passportPoint, String passportSourceKey,
                          String sourceValue, String sourceFingerprint, String passportFingerprint, Boolean confirmed) {}
    record MemberRequest(String name, boolean present) {}
    record MeetingRequest(List<MemberRequest> members, Integer forVotes, Integer againstVotes, Integer invalidVotes,
                          boolean rosterConfirmed, boolean openVoteConfirmed, String remarks, String responses) {}
    record PublicationRuleRequest(String id, String label, List<String> categories, Integer minimum, String applicability, String applicabilityReason, String basis) {}
    record PolicyRequest(Integer minimumPublications, int quorumNumerator, int quorumDenominator, int voteNumerator, int voteDenominator, boolean confirmed, String basis,
                         List<PublicationRuleRequest> publicationRules, Boolean publicationListComplete) {}
    record SaveRequest(Integer expectedVersion, String actor, String reason, List<FactRequest> facts, List<SectionRequest> sections,
                       List<PublicationRequest> publications, List<MappingRequest> specialtyMappings, PolicyRequest policy, MeetingRequest meeting) {}
}
