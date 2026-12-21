package ru.mirea.dissertation.conclusion.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.Project;
import ru.mirea.dissertation.conclusion.application.api.ProjectConflict;
import ru.mirea.dissertation.conclusion.application.port.ProjectRepository;
import ru.mirea.dissertation.audit.application.api.AuditTrail;
@Repository @Profile("postgres & !dev")
class PostgresProjectRepository implements ProjectRepository {
    private final JdbcClient jdbc; private final JsonMapper json; private final AuditTrail audit;
    PostgresProjectRepository(JdbcClient jdbc, JsonMapper json, AuditTrail audit) { this.jdbc = jdbc; this.json = json; this.audit = audit; }
    public Optional<Project> current(UUID id) {
        return jdbc.sql("SELECT body FROM conclusion_project_versions WHERE defense_id = :id ORDER BY version DESC LIMIT 1")
                .param("id", id).query((r,n) -> json.readValue(r.getString(1), Project.class)).optional();
    }
    public Optional<Project> version(UUID id, int version) {
        return jdbc.sql("SELECT body FROM conclusion_project_versions WHERE defense_id = :id AND version = :version")
                .param("id", id).param("version", version).query((r,n) -> json.readValue(r.getString(1), Project.class)).optional();
    }
    public List<Project> history(UUID id) {
        return jdbc.sql("SELECT body FROM conclusion_project_versions WHERE defense_id = :id ORDER BY version")
                .param("id", id).query((r,n) -> json.readValue(r.getString(1), Project.class)).list();
    }
    @Transactional public Project append(Project project, int expected) {
        // Serializes the first revision as well as later ones; no check-then-insert race.
        if (jdbc.sql("SELECT id FROM defenses WHERE id = :id FOR UPDATE").param("id", project.defenseId()).query(UUID.class).optional().isEmpty())
            throw new NoSuchElementException("Защита не найдена");
        int current = current(project.defenseId()).map(Project::version).orElse(0);
        if (current != expected || project.version() != expected + 1) throw new ProjectConflict("Проект изменён в другом окне. Обновите сохранённую версию.");
        jdbc.sql("INSERT INTO conclusion_project_versions(defense_id, version, snapshot_id, body) VALUES (:id, :version, :snapshot, CAST(:body AS jsonb))")
                .param("id", project.defenseId()).param("version", project.version()).param("snapshot", project.snapshotId())
                .param("body", json.writeValueAsString(project)).update();
        audit.record(project.defenseId(), "SAVE_PROJECT", project.actor(), "project-version/" + project.version() + "/" + project.status());
        return project;
    }
    @Transactional public Project appendOffline(Project project, int expected, OfflineDocument document) {
        var result = append(project, expected);
        jdbc.sql("INSERT INTO accepted_project_documents(defense_id, version, filename, sha256, content) VALUES (:id, :version, :filename, :sha, :content)")
                .param("id", project.defenseId()).param("version", project.version()).param("filename", document.filename())
                .param("sha", document.sha256()).param("content", document.content()).update();
        return result;
    }
    public Optional<OfflineDocument> offlineDocument(UUID id, int version) {
        return jdbc.sql("SELECT filename, sha256, content FROM accepted_project_documents WHERE defense_id=:id AND version=:version")
                .param("id", id).param("version", version)
                .query((r,n) -> new OfflineDocument(r.getString("filename"), r.getString("sha256"), r.getBytes("content"))).optional();
    }
}
