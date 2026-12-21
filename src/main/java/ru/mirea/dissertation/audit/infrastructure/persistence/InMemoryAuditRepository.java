package ru.mirea.dissertation.audit.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.audit.application.api.AuditTrail.Entry;
import ru.mirea.dissertation.audit.application.port.AuditRepository;
@Repository @Profile("dev")
class InMemoryAuditRepository implements AuditRepository {
    private final List<Entry> entries=new ArrayList<>();
    public synchronized void append(Entry e){entries.add(e);}
    public synchronized List<Entry> list(UUID id){return entries.stream().filter(e->e.defenseId().equals(id)).toList();}
}
