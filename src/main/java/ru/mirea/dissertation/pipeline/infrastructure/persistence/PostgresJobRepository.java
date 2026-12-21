package ru.mirea.dissertation.pipeline.infrastructure.persistence;
import java.sql.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs.Job;
import ru.mirea.dissertation.pipeline.application.port.JobRepository;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Input;
@Repository @Profile("postgres & !dev")
class PostgresJobRepository implements JobRepository {
    private static final String COLUMNS="id,defense_id,request_key,request_hash,expected_snapshot_id,state,attempts,created_at,started_at,finished_at,result_snapshot_id,error,retained_document_ids";
    private final JdbcClient jdbc;private final JsonMapper json;
    PostgresJobRepository(JdbcClient jdbc,JsonMapper json){this.jdbc=jdbc;this.json=json;}
    @Transactional public Job enqueue(UUID defense,UUID key,UUID expected,String digest,List<Input> inputs,List<String> retained){
        if(jdbc.sql("SELECT id FROM defenses WHERE id=:id FOR UPDATE").param("id",defense).query(UUID.class).optional().isEmpty())throw new NoSuchElementException("Защита не найдена");
        var existing=jdbc.sql("SELECT "+COLUMNS+" FROM extraction_jobs WHERE defense_id=:defense AND request_key=:key").param("defense",defense).param("key",key).query((r,n)->{
            if(!digest.equals(r.getString("request_hash")))throw new IllegalStateException("Ключ запроса уже использован для другого комплекта");return job(r,n);
        }).optional();
        if(existing.isPresent())return existing.get();
        UUID id=UUID.randomUUID();
        jdbc.sql("INSERT INTO extraction_jobs(id,defense_id,request_key,request_hash,expected_snapshot_id,state,inputs_json,retained_document_ids) VALUES(:id,:defense,:key,:hash,:expected,'QUEUED',:inputs,CAST(:retained AS jsonb))")
                .param("id",id).param("defense",defense).param("key",key).param("hash",digest).param("expected",expected,Types.OTHER)
                .param("inputs",json.writeValueAsBytes(inputs)).param("retained",json.writeValueAsString(retained)).update();
        return find(defense,id).orElseThrow();
    }
    public Optional<Job> find(UUID defense,UUID id){return jdbc.sql("SELECT "+COLUMNS+" FROM extraction_jobs WHERE defense_id=:defense AND id=:id").param("defense",defense).param("id",id).query(this::job).optional();}
    public List<Job> list(UUID defense){return jdbc.sql("SELECT "+COLUMNS+" FROM extraction_jobs WHERE defense_id=:defense ORDER BY created_at DESC LIMIT 20").param("defense",defense).query(this::job).list();}
    @Transactional public Optional<Job> claim(){
        var row=jdbc.sql("SELECT "+COLUMNS+" FROM extraction_jobs WHERE state='QUEUED' ORDER BY created_at FOR UPDATE SKIP LOCKED LIMIT 1").query(this::job).optional();
        if(row.isEmpty())return row;var j=row.get();
        jdbc.sql("UPDATE extraction_jobs SET state='RUNNING',attempts=attempts+1,started_at=CURRENT_TIMESTAMP,finished_at=NULL,error='' WHERE id=:id").param("id",j.id()).update();
        return find(j.defenseId(),j.id());
    }
    public List<Input> inputs(UUID id){return List.of(json.readValue(jdbc.sql("SELECT inputs_json FROM extraction_jobs WHERE id=:id").param("id",id).query(byte[].class).single(),Input[].class));}
    public void finish(UUID id,String state,UUID result,String error){jdbc.sql("UPDATE extraction_jobs SET state=:state,result_snapshot_id=:result,error=:error,finished_at=CURRENT_TIMESTAMP WHERE id=:id AND state='RUNNING'")
            .param("state",state).param("result",result,Types.OTHER).param("error",error).param("id",id).update();}
    @Transactional public Job retry(UUID defense,UUID id){
        var j=find(defense,id).orElseThrow(()->new NoSuchElementException("Задание не найдено"));
        if(!j.state().equals("FAILED")||j.attempts()>=3)throw new IllegalStateException("Повтор доступен для сбойного задания, не более трёх попыток");
        if(jdbc.sql("UPDATE extraction_jobs SET state='QUEUED',error='',finished_at=NULL WHERE id=:id AND state='FAILED' AND attempts<3").param("id",id).update()!=1)throw new IllegalStateException("Состояние задания изменилось");
        return find(defense,id).orElseThrow();
    }
    public void recoverInterrupted(){jdbc.sql("UPDATE extraction_jobs SET state=CASE WHEN attempts<3 THEN 'QUEUED' ELSE 'FAILED' END,error='Запуск был прерван. Обработка возобновлена либо требует проверки после трёх попыток.' WHERE state='RUNNING'").update();}
    private Job job(ResultSet r,int n)throws SQLException{
        var started=r.getObject("started_at",OffsetDateTime.class);var finished=r.getObject("finished_at",OffsetDateTime.class);
        return new Job(r.getObject("id",UUID.class),r.getObject("defense_id",UUID.class),r.getObject("request_key",UUID.class),r.getObject("expected_snapshot_id",UUID.class),r.getString("state"),r.getInt("attempts"),
                r.getObject("created_at",OffsetDateTime.class).toInstant(),started==null?null:started.toInstant(),finished==null?null:finished.toInstant(),r.getObject("result_snapshot_id",UUID.class),r.getString("error"),List.of(json.readValue(r.getString("retained_document_ids"),String[].class)));
    }
}
