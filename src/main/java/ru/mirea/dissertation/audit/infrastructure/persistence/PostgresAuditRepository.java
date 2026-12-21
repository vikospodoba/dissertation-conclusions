package ru.mirea.dissertation.audit.infrastructure.persistence;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.audit.application.api.AuditTrail.Entry;
import ru.mirea.dissertation.audit.application.port.AuditRepository;
@Repository @Profile("postgres & !dev")
class PostgresAuditRepository implements AuditRepository {
    private final JdbcClient jdbc;
    PostgresAuditRepository(JdbcClient jdbc){this.jdbc=jdbc;}
    public void append(Entry e){jdbc.sql("INSERT INTO local_audit(id,defense_id,created_at,action,actor,resource) VALUES(:id,:defense,:created,:action,:actor,:resource)")
            .param("id",e.id()).param("defense",e.defenseId()).param("created",OffsetDateTime.ofInstant(e.createdAt(),ZoneOffset.UTC)).param("action",e.action()).param("actor",e.actor()).param("resource",e.resource()).update();}
    public List<Entry> list(UUID id){return jdbc.sql("SELECT * FROM local_audit WHERE defense_id=:id ORDER BY created_at,id LIMIT 10000").param("id",id).query((r,n)->new Entry(r.getObject("id",UUID.class),r.getObject("defense_id",UUID.class),r.getObject("created_at",OffsetDateTime.class).toInstant(),r.getString("action"),r.getString("actor"),r.getString("resource"))).list();}
}
