package ru.mirea.dissertation.audit.application.usecase;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import ru.mirea.dissertation.audit.application.api.AuditTrail;
import ru.mirea.dissertation.audit.application.port.AuditRepository;
@Service
final class AuditService implements AuditTrail {
    private final AuditRepository repository;
    AuditService(AuditRepository repository){this.repository=repository;}
    public void record(UUID defense,String action,String actor,String resource){
        if(action==null||action.length()>100||actor==null||actor.length()>200||resource==null||resource.length()>2000)throw new IllegalArgumentException("Некорректное событие журнала");
        repository.append(new Entry(UUID.randomUUID(),defense,Instant.now(),action,actor,resource));
    }
    public List<Entry> list(UUID id){return repository.list(id);}
}
