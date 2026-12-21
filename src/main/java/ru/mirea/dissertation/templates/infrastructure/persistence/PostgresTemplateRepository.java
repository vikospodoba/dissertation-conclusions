package ru.mirea.dissertation.templates.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog.Entry;
import ru.mirea.dissertation.templates.application.port.TemplateRepository;
@Repository @Profile("postgres & !dev")
class PostgresTemplateRepository implements TemplateRepository {
    private final JdbcClient jdbc;private final JsonMapper json;
    PostgresTemplateRepository(JdbcClient jdbc,JsonMapper json){this.jdbc=jdbc;this.json=json;}
    public void save(Entry e,byte[] content){jdbc.sql("INSERT INTO conclusion_templates(id,metadata,content) VALUES(:id,CAST(:meta AS jsonb),:content)").param("id",e.id()).param("meta",json.writeValueAsString(e)).param("content",content).update();}
    @org.springframework.transaction.annotation.Transactional public void append(Entry e,byte[] content,int expected){
        jdbc.sql("INSERT INTO template_series(code,version) VALUES(:code,0) ON CONFLICT DO NOTHING").param("code",e.code()).update();
        int current=jdbc.sql("SELECT version FROM template_series WHERE code=:code FOR UPDATE").param("code",e.code()).query(Integer.class).single();
        if(current!=expected||e.version()!=expected+1)throw new IllegalStateException("Серия шаблонов изменилась. Обновите каталог.");
        save(e,content);
        jdbc.sql("UPDATE template_series SET version=:version WHERE code=:code").param("version",e.version()).param("code",e.code()).update();
    }
    public List<Entry> list(){return jdbc.sql("SELECT metadata FROM conclusion_templates ORDER BY created_at DESC").query((r,n)->json.readValue(r.getString(1),Entry.class)).list();}
    public Optional<Entry> find(UUID id){return jdbc.sql("SELECT metadata FROM conclusion_templates WHERE id=:id").param("id",id).query((r,n)->json.readValue(r.getString(1),Entry.class)).optional();}
    public byte[] original(UUID id){return jdbc.sql("SELECT content FROM conclusion_templates WHERE id=:id").param("id",id).query(byte[].class).single();}
}
