package ru.mirea.dissertation.conclusion.application.usecase;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.conclusion.application.api.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis.*;
import ru.mirea.dissertation.conclusion.application.port.*;
import ru.mirea.dissertation.conclusion.domain.ProjectRules;

@Service
final class SectionSynthesisService implements SectionSynthesis {
    private final SynthesisRepository jobs; private final ConclusionProjects projects; private final TextSynthesis model; private final ProjectDocument documents;
    SectionSynthesisService(SynthesisRepository jobs, ConclusionProjects projects, TextSynthesis model, ProjectDocument documents) { this.jobs = jobs; this.projects = projects; this.model = model; this.documents = documents; }
    public ModelStatus modelStatus() { return model.status(); }
    public Job enqueue(UUID defense, UUID key, String section, int expected, String actor, String reason) {
        Objects.requireNonNull(key, "Нужен ключ запроса"); ProjectRules.actor(actor); ProjectRules.reason(reason); ProjectRules.text(section, 100, "раздел");
        String hash = ProjectInputs.hash(expected + ":" + section + ":" + actor + ":" + reason);
        var prior = jobs.byRequest(defense, key);
        if (prior.isPresent()) { if (!prior.get().requestHash().equals(hash)) throw new IllegalStateException("Ключ запроса уже использован для другого задания"); return prior.get(); }
        var input = projects.synthesisInput(defense, section, expected);
        return jobs.enqueue(defense, key, hash, input, actor.trim(), reason);
    }
    public List<Job> list(UUID defense) { return jobs.list(defense); }
    public Detail find(UUID defense, UUID id) { return jobs.find(defense, id).orElseThrow(() -> new NoSuchElementException("Задание генерации не найдено")); }
    public Job retry(UUID defense, UUID id) { var detail = find(defense, id); requireCurrent(detail.input()); return jobs.retry(defense, id); }
    public Project apply(UUID defense, UUID id, String actor, String reason, boolean replaceManual) {
        ProjectRules.actor(actor); ProjectRules.reason(reason); var detail = find(defense, id); var job = detail.job();
        if (job.state().equals("APPLIED")) return projects.version(defense, job.resultVersion());
        if (!job.state().equals("READY") || detail.draft() == null || !detail.draft().issues().isEmpty()) throw new IllegalStateException("Результат не готов к применению. Просмотрите замечания генерации.");
        var draft = detail.draft();
        if (draft.verification().size() != draft.claims().size() || draft.verification().stream().anyMatch(v -> !v.verdict().equals("SUPPORTED")))
            throw new IllegalStateException("Результат не прошёл проверку смысловой связи");
        // The project service performs the final version check and idempotent append, including crash recovery.
        var result = projects.applySynthesis(defense, job.sectionId(), job.expectedVersion(), job.id(), draft.claims(),
                draft.promptVersion() + "/" + draft.model() + "@" + draft.modelDigest(), actor, reason, replaceManual);
        jobs.applied(id, result.version()); return result;
    }
    /** A separate, marked review artifact. Export never applies jobs or confirms source fields. */
    public byte[] previewDocx(UUID defense, int expectedVersion) {
        var project = projects.current(defense);
        if (project.version() != expectedVersion) throw new ProjectConflict("Редакция проекта изменилась. Обновите страницу.");
        ProjectRules.writable(project.status());
        var latest = new LinkedHashMap<String, Job>();
        jobs.list(defense).stream().filter(j -> j.expectedVersion() == expectedVersion)
                .sorted(Comparator.comparing(Job::createdAt).reversed()).forEach(j -> latest.putIfAbsent(j.sectionId(), j));
        var sections = new ArrayList<Section>(); var omitted = new ArrayList<String>(); int included = 0;
        for (var section : project.sections()) {
            var job = latest.get(section.id());
            if (job == null || section.manual() || !section.claims().isEmpty()
                    || !Set.of("READY", "NEEDS_SOURCES").contains(job.state())) {
                boolean rejected = job != null && !section.manual() && section.claims().isEmpty();
                sections.add(rejected ? unavailablePreview(section) : section);
                if (rejected) omitted.add(section.title());
                continue;
            }
            var detail = find(defense, job.id()); var draft = detail.draft();
            requireCurrent(detail.input());
            if (draft == null || draft.issues().stream().anyMatch(i -> !i.code().equals("SOURCE_UNCONFIRMED"))
                    || !SynthesisGrounding.inspect(detail.input(), draft.claims()).isEmpty()
                    || draft.verification().size() != draft.claims().size()
                    || draft.verification().stream().anyMatch(v -> !v.verdict().equals("SUPPORTED")))
            {
                // Recheck stored generations against the current guards. A bad section must not
                // leak into an export or hide the valid drafts from other sections.
                sections.add(unavailablePreview(section)); omitted.add(section.title()); continue;
            }
            var claims = new ArrayList<Claim>(); int index = 0;
            for (var candidate : draft.claims()) {
                var grouped = new LinkedHashMap<String, List<Source>>();
                for (var citation : candidate.citations()) {
                    var packet = detail.input().sources().stream().filter(s -> s.id().equals(citation.sourceId())).findFirst().orElseThrow();
                    var src = packet.source();
                    grouped.computeIfAbsent(packet.factKey(), k -> new ArrayList<>()).add(new Source(src.snapshotId(), src.documentId(), src.sha256(), src.filename(), src.page(), citation.quote(), src.method()));
                }
                var bases = grouped.entrySet().stream().map(entry -> {
                    var fact = project.facts().stream().filter(f -> f.key().equals(entry.getKey())).findFirst().orElseThrow();
                    return new ClaimBasis(fact.key(), fact.fingerprint(), fact.value(), entry.getValue().stream().distinct().toList());
                }).toList();
                claims.add(new Claim("preview-" + job.id() + "-" + (++index), candidate.text(), "MODEL_SYNTHESIS", false, bases, job.actor(), job.finishedAt(),
                        draft.promptVersion() + "/" + draft.model() + "@" + draft.modelDigest() + "/run:" + job.id()));
            }
            sections.add(new Section(section.id(), section.title(), ProjectStatements.join(claims), false, false,
                    claims.stream().flatMap(c -> c.bases().stream()).map(ClaimBasis::factKey).distinct().toList(), claims)); included++;
        }
        if (included == 0) throw new IllegalStateException("Нет актуальных черновиков, прошедших автоматические проверки. Подготовьте текст разделов.");
        // Check the version again before rendering. The exported label always identifies the pinned input version.
        if (projects.current(defense).version() != expectedVersion) throw new ProjectConflict("Проект изменился во время подготовки выгрузки.");
        return documents.render(new Project(project.defenseId(), project.snapshotId(), project.cardRevision(), project.version(), "SYNTHESIS_PREVIEW",
                project.actor(), project.savedAt(), "Предварительный просмотр; включено разделов генерации: " + included
                        + (omitted.isEmpty() ? "" : ". Не включены черновики разделов: " + String.join(", ", omitted)
                        + ". Исходные цитаты оставлены в приложении с основаниями"), project.templateVersion(),
                project.facts(), sections, project.publications(), project.specialtyMappings(), project.policy(), project.meeting()));
    }
    private static Section unavailablePreview(Section section) {
        return new Section(section.id(), section.title(),
                "[Черновик раздела не прошёл проверки. Требуется повторная генерация или ручная подготовка. Исходные цитаты сохранены в карточке и приложении с основаниями.]",
                false, false, section.bases(), List.of());
    }
    public void recoverInterrupted() { jobs.recoverInterrupted(); }
    public void runNext() {
        var next = jobs.claim(); if (next.isEmpty()) return; var job = next.get(); Draft draft = null; long started = System.nanoTime();
        try {
            var detail = find(job.defenseId(), job.id()); var input = detail.input(); requireCurrent(input);
            if (job.attempts() == 1 && Duration.between(job.createdAt(), Instant.now()).toMinutes() >= 30) throw new SynthesisFailure("TIME_LIMIT", "Задание ожидало более 30 минут. Запустите генерацию заново.");
            var generated = model.generate(input);
            var issues = new ArrayList<>(SynthesisGrounding.inspect(input, generated.claims()));
            var verification = List.<Verification>of();
            if (issues.isEmpty()) {
                verification = model.verify(input, generated);
                var indexes = new HashSet<Integer>();
                for (var v : verification) {
                    if (v.index() < 1 || v.index() > generated.claims().size() || !indexes.add(v.index())) issues.add(new Issue("VERIFICATION_SCHEMA", "Нарушена нумерация смысловой проверки", 0));
                    if (!v.verdict().equals("SUPPORTED")) issues.add(new Issue("SEMANTIC_" + v.verdict(), v.reason(), v.index()));
                }
                if (verification.size() != generated.claims().size()) issues.add(new Issue("VERIFICATION_MISSING", "Не все утверждения прошли смысловую проверку", 0));
            }
            String state = issues.isEmpty() ? "READY" : "REJECTED";
            if (issues.isEmpty() && generated.claims().stream().flatMap(c -> c.citations().stream()).anyMatch(c -> input.sources().stream().anyMatch(s -> s.id().equals(c.sourceId()) && !s.confirmed()))) {
                issues.add(new Issue("SOURCE_UNCONFIRMED", "Предварительный текст: поля-источники ещё не подтверждены. Проверьте их и повторите генерацию; применение этой редакции недоступно.", 0));
                state = "NEEDS_SOURCES";
            }
            draft = new Draft(generated.claims(), generated.notes(), verification, issues, generated.model(), generated.modelDigest(), generated.promptVersion(), Duration.ofNanos(System.nanoTime() - started).toMillis());
            requireCurrent(input);
            jobs.finish(job.id(), state, draft, "");
        } catch (ProjectConflict e) { jobs.finish(job.id(), "STALE", draft, "Проект или источники изменились. Результат автоматически не применяется; создайте новое задание."); }
        catch (SynthesisFailure e) { jobs.finish(job.id(), "FAILED", draft, e.code() + ": " + e.getMessage()); }
        catch (RuntimeException e) { jobs.finish(job.id(), "FAILED", draft, "GENERATION_FAILED: не удалось завершить генерацию. Проект не изменён."); }
    }
    private void requireCurrent(SynthesisInput input) {
        var current = projects.synthesisInput(input.defenseId(), input.sectionId(), input.projectVersion());
        if (!current.inputHash().equals(input.inputHash())) throw new ProjectConflict("Основания изменились");
    }
}
