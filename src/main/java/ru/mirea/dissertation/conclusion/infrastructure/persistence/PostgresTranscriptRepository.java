package ru.mirea.dissertation.conclusion.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.TranscriptReport;
import ru.mirea.dissertation.conclusion.application.port.TranscriptRepository;
@Repository @Profile("postgres & !dev")
class PostgresTranscriptRepository implements TranscriptRepository {
    private final JdbcClient jdbc;private final JsonMapper json;
    PostgresTranscriptRepository(JdbcClient jdbc,JsonMapper json){this.jdbc=jdbc;this.json=json;}
    public void save(TranscriptReport r,String text){jdbc.sql("INSERT INTO transcript_comparisons(id,defense_id,project_version,report,source_text) VALUES(:id,:defense,:version,CAST(:report AS jsonb),:text)")
            .param("id",r.id()).param("defense",r.defenseId()).param("version",r.acceptedVersion()).param("report",json.writeValueAsString(r)).param("text",text).update();}
    public List<TranscriptReport> list(UUID id){return jdbc.sql("SELECT report FROM transcript_comparisons WHERE defense_id=:id ORDER BY created_at DESC").param("id",id).query((r,n)->json.readValue(r.getString(1),TranscriptReport.class)).list();}
    public Optional<StoredTranscript> find(UUID id,UUID reportId){return jdbc.sql("SELECT report, source_text FROM transcript_comparisons WHERE defense_id=:id AND id=:report")
            .param("id",id).param("report",reportId).query((r,n)->new StoredTranscript(json.readValue(r.getString("report"),TranscriptReport.class),r.getString("source_text"))).optional();}
}
