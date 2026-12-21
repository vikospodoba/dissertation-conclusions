package ru.mirea.dissertation.conclusion.infrastructure.persistence;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.TranscriptReport;
import ru.mirea.dissertation.conclusion.application.port.TranscriptRepository;
@Repository @Profile("dev")
class InMemoryTranscriptRepository implements TranscriptRepository {
    private final List<TranscriptReport> reports=new ArrayList<>();
    private final Map<UUID,StoredTranscript> sources=new HashMap<>();
    public synchronized void save(TranscriptReport r,String text){reports.add(r);sources.put(r.id(),new StoredTranscript(r,text));}
    public synchronized List<TranscriptReport> list(UUID id){return reports.reversed().stream().filter(r->r.defenseId().equals(id)).toList();}
    public synchronized Optional<StoredTranscript> find(UUID id,UUID reportId){return Optional.ofNullable(sources.get(reportId)).filter(s->s.report().defenseId().equals(id));}
}
