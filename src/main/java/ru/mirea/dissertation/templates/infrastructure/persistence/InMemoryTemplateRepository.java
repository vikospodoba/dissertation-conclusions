package ru.mirea.dissertation.templates.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog.Entry;
import ru.mirea.dissertation.templates.application.port.TemplateRepository;
@Repository @Profile("dev")
class InMemoryTemplateRepository implements TemplateRepository {
    private final Map<UUID,Entry> entries=new LinkedHashMap<>();private final Map<UUID,byte[]> content=new HashMap<>();
    public synchronized void save(Entry e,byte[] bytes){entries.put(e.id(),e);content.put(e.id(),bytes.clone());}
    public synchronized void append(Entry e,byte[] bytes,int expected){
        int current=entries.values().stream().filter(v->v.code().equals(e.code())).mapToInt(Entry::version).max().orElse(0);
        if(current!=expected||e.version()!=expected+1)throw new IllegalStateException("Серия шаблонов изменилась. Обновите каталог.");
        save(e,bytes);
    }
    public synchronized List<Entry> list(){return List.copyOf(entries.values()).reversed();}
    public synchronized Optional<Entry> find(UUID id){return Optional.ofNullable(entries.get(id));}
    public synchronized byte[] original(UUID id){return content.get(id).clone();}
}
