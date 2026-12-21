package ru.mirea.dissertation.conclusion.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Project;
import ru.mirea.dissertation.conclusion.application.api.ProjectConflict;
import ru.mirea.dissertation.conclusion.application.port.ProjectRepository;
import ru.mirea.dissertation.audit.application.api.AuditTrail;
@Repository @Profile("dev")
class InMemoryProjectRepository implements ProjectRepository {
    private final Map<UUID, List<Project>> projects = new HashMap<>();
    private final Map<UUID, Map<Integer, OfflineDocument>> offline = new HashMap<>();
    private final AuditTrail audit;
    InMemoryProjectRepository(AuditTrail audit) { this.audit = audit; }
    public synchronized Optional<Project> current(UUID id) { return history(id).stream().reduce((a,b) -> b); }
    public synchronized Optional<Project> version(UUID id, int version) { return history(id).stream().filter(p -> p.version() == version).findFirst(); }
    public synchronized List<Project> history(UUID id) { return List.copyOf(projects.getOrDefault(id, List.of())); }
    public synchronized Project append(Project project, int expected) {
        int current = current(project.defenseId()).map(Project::version).orElse(0);
        if (current != expected || project.version() != expected + 1) throw new ProjectConflict("Проект изменён в другом окне. Обновите сохранённую версию.");
        projects.computeIfAbsent(project.defenseId(), key -> new ArrayList<>()).add(project);
        audit.record(project.defenseId(), "SAVE_PROJECT", project.actor(), "project-version/" + project.version() + "/" + project.status()); return project;
    }
    public synchronized Project appendOffline(Project project, int expected, OfflineDocument document) {
        var result = append(project, expected);
        offline.computeIfAbsent(project.defenseId(), k -> new HashMap<>()).put(project.version(), document); return result;
    }
    public synchronized Optional<OfflineDocument> offlineDocument(UUID id, int version) {
        return Optional.ofNullable(offline.getOrDefault(id, Map.of()).get(version));
    }
}
