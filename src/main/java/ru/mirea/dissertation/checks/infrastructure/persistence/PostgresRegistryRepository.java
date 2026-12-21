package ru.mirea.dissertation.checks.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.checks.application.api.CheckRegistry.Version;
import ru.mirea.dissertation.checks.application.port.RegistryRepository;
@Repository @Profile("postgres & !dev")
class PostgresRegistryRepository implements RegistryRepository {
    private final JdbcClient jdbc;private final JsonMapper json;
    PostgresRegistryRepository(JdbcClient jdbc,JsonMapper json){this.jdbc=jdbc;this.json=json;}
    @Transactional public void append(Version v,int expected){
        jdbc.sql("INSERT INTO check_registry_series(code,version) VALUES(:code,0) ON CONFLICT DO NOTHING").param("code",v.code()).update();
        int current=jdbc.sql("SELECT version FROM check_registry_series WHERE code=:code FOR UPDATE").param("code",v.code()).query(Integer.class).single();
        if(current!=expected||v.version()!=expected+1)throw new IllegalStateException("Реестр изменился. Обновите каталог.");
        jdbc.sql("INSERT INTO check_registry_versions(id,code,version,body) VALUES(:id,:code,:version,CAST(:body AS jsonb))")
                .param("id",v.id()).param("code",v.code()).param("version",v.version()).param("body",json.writeValueAsString(v)).update();
        jdbc.sql("UPDATE check_registry_series SET version=:version WHERE code=:code").param("version",v.version()).param("code",v.code()).update();
    }
    public List<Version> list(){return jdbc.sql("SELECT body FROM check_registry_versions ORDER BY code,version DESC").query((r,n)->json.readValue(r.getString(1),Version.class)).list();}
    public Optional<Version> find(UUID id){return jdbc.sql("SELECT body FROM check_registry_versions WHERE id=:id").param("id",id).query((r,n)->json.readValue(r.getString(1),Version.class)).optional();}
}
