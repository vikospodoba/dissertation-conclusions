package ru.mirea.dissertation.checks.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.checks.application.api.CheckRegistry.Version;
import ru.mirea.dissertation.checks.application.port.RegistryRepository;
@Repository @Profile("dev")
class InMemoryRegistryRepository implements RegistryRepository {
    private final Map<UUID,Version> versions=new LinkedHashMap<>();
    public synchronized void append(Version v,int expected){
        int current=versions.values().stream().filter(e->e.code().equals(v.code())).mapToInt(Version::version).max().orElse(0);
        if(current!=expected||v.version()!=expected+1)throw new IllegalStateException("Реестр изменился. Обновите каталог.");versions.put(v.id(),v);
    }
    public synchronized List<Version> list(){return List.copyOf(versions.values()).reversed();}
    public synchronized Optional<Version> find(UUID id){return Optional.ofNullable(versions.get(id));}
}
