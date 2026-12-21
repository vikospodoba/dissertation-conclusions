package ru.mirea.dissertation.pipeline.application.port;
import java.util.*;
import ru.mirea.dissertation.pipeline.application.api.ExtractionJobs.Job;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.Input;
public interface JobRepository {
    default Job enqueue(UUID defense, UUID key, UUID expected, String digest, List<Input> inputs) {
        return enqueue(defense, key, expected, digest, inputs, List.of());
    }
    Job enqueue(UUID defense, UUID key, UUID expected, String digest, List<Input> inputs, List<String> retainedDocumentIds);
    Optional<Job> find(UUID defense, UUID id);
    List<Job> list(UUID defense);
    Optional<Job> claim();
    List<Input> inputs(UUID id);
    void finish(UUID id, String state, UUID result, String error);
    Job retry(UUID defense, UUID id);
    void recoverInterrupted();
}
