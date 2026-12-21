package ru.mirea.dissertation.conclusion.infrastructure.persistence;

import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.SynthesisInput;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis.*;
import ru.mirea.dissertation.conclusion.application.port.SynthesisRepository;

@Repository @Profile("dev")
class InMemorySynthesisRepository implements SynthesisRepository {
    private final Map<UUID, Detail> data = new LinkedHashMap<>();
    public synchronized Optional<Job> byRequest(UUID defense, UUID key) { return data.values().stream().map(Detail::job).filter(j -> j.defenseId().equals(defense) && j.requestKey().equals(key)).findFirst(); }
    public synchronized Job enqueue(UUID defense, UUID key, String hash, SynthesisInput input, String actor, String reason) {
        var prior = byRequest(defense, key);
        if (prior.isPresent()) { if (!prior.get().requestHash().equals(hash)) throw new IllegalStateException("Ключ уже использован для другого запроса"); return prior.get(); }
        var job = new Job(UUID.randomUUID(), defense, key, hash, input.sectionId(), input.projectVersion(), "QUEUED", 0, actor, reason, Instant.now(), null, null, null, "");
        data.put(job.id(), new Detail(job, input, null)); return job;
    }
    public synchronized Optional<Detail> find(UUID defense, UUID id) { return Optional.ofNullable(data.get(id)).filter(d -> d.job().defenseId().equals(defense)); }
    public synchronized List<Job> list(UUID defense) { return data.values().stream().map(Detail::job).filter(j -> j.defenseId().equals(defense)).sorted(Comparator.comparing(Job::createdAt).reversed()).limit(20).toList(); }
    public synchronized Optional<Job> claim() {
        var queued = data.values().stream().map(Detail::job).filter(j -> j.state().equals("QUEUED")).findFirst();
        if (queued.isEmpty()) return queued; var j = queued.get();
        var claimed = new Job(j.id(), j.defenseId(), j.requestKey(), j.requestHash(), j.sectionId(), j.expectedVersion(), "RUNNING", j.attempts() + 1, j.actor(), j.reason(), j.createdAt(), Instant.now(), null, null, "");
        data.put(j.id(), new Detail(claimed, data.get(j.id()).input(), null)); return Optional.of(claimed);
    }
    public synchronized void finish(UUID id, String state, Draft draft, String error) {
        var detail = data.get(id); if (detail == null || !detail.job().state().equals("RUNNING")) return;
        data.put(id, new Detail(updated(detail.job(), state, null, error), detail.input(), draft));
    }
    public synchronized void applied(UUID id, int version) {
        var d = data.get(id); if (d == null || !Set.of("READY", "APPLIED").contains(d.job().state())) throw new IllegalStateException("Результат не готов к применению");
        data.put(id, new Detail(updated(d.job(), "APPLIED", version, ""), d.input(), d.draft()));
    }
    public synchronized Job retry(UUID defense, UUID id) {
        var d = find(defense, id).orElseThrow();
        if (!d.job().state().equals("FAILED") || d.job().attempts() >= 3) throw new IllegalStateException("Повтор доступен после сбоя, не более трёх попыток");
        var j = updated(d.job(), "QUEUED", null, ""); data.put(id, new Detail(j, d.input(), null)); return j;
    }
    public synchronized void recoverInterrupted() {
        for (var id : new ArrayList<>(data.keySet())) { var d = data.get(id); if (d.job().state().equals("RUNNING")) data.put(id, new Detail(updated(d.job(), d.job().attempts() < 3 ? "QUEUED" : "FAILED", null, "Запуск был прерван"), d.input(), null)); }
    }
    private static Job updated(Job j, String state, Integer version, String error) {
        return new Job(j.id(), j.defenseId(), j.requestKey(), j.requestHash(), j.sectionId(), j.expectedVersion(), state, j.attempts(), j.actor(), j.reason(), j.createdAt(), j.startedAt(), state.equals("QUEUED") ? null : Instant.now(), version, error);
    }
}
