package ru.mirea.dissertation.pipeline.infrastructure.persistence;
import java.time.Instant;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs.Job;
import ru.mirea.dissertation.pipeline.application.port.JobRepository;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Input;
@Repository @Profile("dev")
class InMemoryJobRepository implements JobRepository {
    private final Map<UUID,Job> jobs=new LinkedHashMap<>();private final Map<UUID,List<Input>> inputs=new HashMap<>();private final Map<UUID,String> hashes=new HashMap<>();
    public synchronized Job enqueue(UUID defense,UUID key,UUID expected,String digest,List<Input> data,List<String> retained){
        var existing=jobs.values().stream().filter(j->j.defenseId().equals(defense)&&j.requestKey().equals(key)).findFirst();
        if(existing.isPresent()){if(!digest.equals(hashes.get(existing.get().id())))throw new IllegalStateException("Ключ запроса уже использован для другого комплекта");return existing.get();}
        var job=new Job(UUID.randomUUID(),defense,key,expected,"QUEUED",0,Instant.now(),null,null,null,"",retained);jobs.put(job.id(),job);inputs.put(job.id(),List.copyOf(data));hashes.put(job.id(),digest);return job;
    }
    public synchronized Optional<Job> find(UUID defense,UUID id){return Optional.ofNullable(jobs.get(id)).filter(j->j.defenseId().equals(defense));}
    public synchronized List<Job> list(UUID defense){return jobs.values().stream().filter(j->j.defenseId().equals(defense)).sorted(Comparator.comparing(Job::createdAt).reversed()).limit(20).toList();}
    public synchronized Optional<Job> claim(){var next=jobs.values().stream().filter(j->j.state().equals("QUEUED")).findFirst();if(next.isEmpty())return next;var j=next.get();var updated=new Job(j.id(),j.defenseId(),j.requestKey(),j.expectedSnapshotId(),"RUNNING",j.attempts()+1,j.createdAt(),Instant.now(),null,null,"",j.retainedDocumentIds());jobs.put(j.id(),updated);return Optional.of(updated);}
    public synchronized List<Input> inputs(UUID id){return inputs.getOrDefault(id,List.of());}
    public synchronized void finish(UUID id,String state,UUID result,String error){var j=jobs.get(id);if(j==null||!j.state().equals("RUNNING"))return;jobs.put(id,new Job(j.id(),j.defenseId(),j.requestKey(),j.expectedSnapshotId(),state,j.attempts(),j.createdAt(),j.startedAt(),Instant.now(),result,error,j.retainedDocumentIds()));}
    public synchronized Job retry(UUID defense,UUID id){var j=find(defense,id).orElseThrow();if(!j.state().equals("FAILED")||j.attempts()>=3)throw new IllegalStateException("Повтор доступен для сбойного задания, не более трёх попыток");var n=new Job(j.id(),j.defenseId(),j.requestKey(),j.expectedSnapshotId(),"QUEUED",j.attempts(),j.createdAt(),j.startedAt(),null,null,"",j.retainedDocumentIds());jobs.put(id,n);return n;}
    public synchronized void recoverInterrupted(){for(var j:new ArrayList<>(jobs.values()))if(j.state().equals("RUNNING"))jobs.put(j.id(),new Job(j.id(),j.defenseId(),j.requestKey(),j.expectedSnapshotId(),j.attempts()<3?"QUEUED":"FAILED",j.attempts(),j.createdAt(),j.startedAt(),null,null,"Запуск был прерван",j.retainedDocumentIds()));}
}
