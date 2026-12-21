package ru.mirea.dissertation.conclusion.infrastructure.persistence;

import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.SynthesisInput;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis.*;
import ru.mirea.dissertation.conclusion.application.port.SynthesisRepository;

@Repository @Profile("postgres & !dev")
class PostgresSynthesisRepository implements SynthesisRepository {
    private static final String COLUMNS = "id,defense_id,request_key,request_hash,section_id,expected_version,state,attempts,actor,reason,created_at,started_at,finished_at,result_version,error";
    private final JdbcClient jdbc; private final JsonMapper json;
    PostgresSynthesisRepository(JdbcClient jdbc, JsonMapper json) { this.jdbc = jdbc; this.json = json; }
    public Optional<Job> byRequest(UUID defense, UUID key) { return jdbc.sql("SELECT " + COLUMNS + " FROM section_synthesis_jobs WHERE defense_id=:defense AND request_key=:key").param("defense", defense).param("key", key).query(this::job).optional(); }
    @Transactional public Job enqueue(UUID defense, UUID key, String hash, SynthesisInput input, String actor, String reason) {
        if (jdbc.sql("SELECT id FROM defenses WHERE id=:id FOR UPDATE").param("id", defense).query(UUID.class).optional().isEmpty()) throw new NoSuchElementException("Защита не найдена");
        var prior = byRequest(defense, key);
        if (prior.isPresent()) { if (!prior.get().requestHash().equals(hash)) throw new IllegalStateException("Ключ уже использован для другого запроса"); return prior.get(); }
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO section_synthesis_jobs(id,defense_id,request_key,request_hash,section_id,expected_version,actor,reason,input_json) VALUES(:id,:defense,:key,:hash,:section,:version,:actor,:reason,:input)")
                .param("id", id).param("defense", defense).param("key", key).param("hash", hash).param("section", input.sectionId()).param("version", input.projectVersion())
                .param("actor", actor).param("reason", reason).param("input", json.writeValueAsBytes(input)).update();
        return byRequest(defense, key).orElseThrow();
    }
    public Optional<Detail> find(UUID defense, UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + ",input_json,draft_json FROM section_synthesis_jobs WHERE defense_id=:defense AND id=:id").param("defense", defense).param("id", id).query((r,n) -> {
            byte[] draft = r.getBytes("draft_json");
            return new Detail(job(r,n), json.readValue(r.getBytes("input_json"), SynthesisInput.class), draft == null ? null : json.readValue(draft, Draft.class));
        }).optional();
    }
    public List<Job> list(UUID defense) { return jdbc.sql("SELECT " + COLUMNS + " FROM section_synthesis_jobs WHERE defense_id=:defense ORDER BY created_at DESC LIMIT 20").param("defense", defense).query(this::job).list(); }
    @Transactional public Optional<Job> claim() {
        var row = jdbc.sql("SELECT " + COLUMNS + " FROM section_synthesis_jobs WHERE state='QUEUED' ORDER BY created_at FOR UPDATE SKIP LOCKED LIMIT 1").query(this::job).optional();
        if (row.isEmpty()) return row; var j = row.get();
        jdbc.sql("UPDATE section_synthesis_jobs SET state='RUNNING',attempts=attempts+1,started_at=CURRENT_TIMESTAMP,finished_at=NULL,error='',draft_json=NULL WHERE id=:id").param("id", j.id()).update();
        return byRequest(j.defenseId(), j.requestKey());
    }
    public void finish(UUID id, String state, Draft draft, String error) {
        jdbc.sql("UPDATE section_synthesis_jobs SET state=:state,draft_json=:draft,error=:error,finished_at=CURRENT_TIMESTAMP WHERE id=:id AND state='RUNNING'")
                .param("state", state).param("draft", draft == null ? null : json.writeValueAsBytes(draft), Types.BINARY).param("error", error).param("id", id).update();
    }
    public void applied(UUID id, int version) {
        if (jdbc.sql("UPDATE section_synthesis_jobs SET state='APPLIED',result_version=:version WHERE id=:id AND state IN ('READY','APPLIED')").param("version", version).param("id", id).update() != 1)
            throw new IllegalStateException("Результат не готов к применению");
    }
    @Transactional public Job retry(UUID defense, UUID id) {
        if (jdbc.sql("UPDATE section_synthesis_jobs SET state='QUEUED',error='',finished_at=NULL WHERE defense_id=:defense AND id=:id AND state='FAILED' AND attempts<3")
                .param("defense", defense).param("id", id).update() != 1) throw new IllegalStateException("Повтор доступен после сбоя, не более трёх попыток");
        return find(defense, id).orElseThrow().job();
    }
    public void recoverInterrupted() { jdbc.sql("UPDATE section_synthesis_jobs SET state=CASE WHEN attempts<3 THEN 'QUEUED' ELSE 'FAILED' END,error='Запуск был прерван; обработка возобновлена либо требует проверки' WHERE state='RUNNING'").update(); }
    private Job job(ResultSet r, int n) throws SQLException {
        var started = r.getObject("started_at", OffsetDateTime.class); var finished = r.getObject("finished_at", OffsetDateTime.class);
        return new Job(r.getObject("id", UUID.class), r.getObject("defense_id", UUID.class), r.getObject("request_key", UUID.class), r.getString("request_hash"), r.getString("section_id"), r.getInt("expected_version"),
                r.getString("state"), r.getInt("attempts"), r.getString("actor"), r.getString("reason"), r.getObject("created_at", OffsetDateTime.class).toInstant(), started == null ? null : started.toInstant(),
                finished == null ? null : finished.toInstant(), r.getObject("result_version", Integer.class), r.getString("error"));
    }
}
