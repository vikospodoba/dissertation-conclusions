package ru.mirea.dissertation.conclusion.application.port;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Project;
public interface ProjectRepository {
    Optional<Project> current(UUID defenseId);
    Optional<Project> version(UUID defenseId, int version);
    List<Project> history(UUID defenseId);
    Project append(Project project, int expectedVersion);
    Project appendOffline(Project project, int expectedVersion, OfflineDocument document);
    Optional<OfflineDocument> offlineDocument(UUID defenseId, int version);
    record OfflineDocument(String filename, String sha256, byte[] content) {
        public OfflineDocument { content = content.clone(); }
        @Override public byte[] content() { return content.clone(); }
    }
}
