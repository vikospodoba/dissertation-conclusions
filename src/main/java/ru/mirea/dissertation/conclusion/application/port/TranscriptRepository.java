package ru.mirea.dissertation.conclusion.application.port;
import java.util.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.TranscriptReport;
public interface TranscriptRepository {
    void save(TranscriptReport report,String text);
    List<TranscriptReport> list(UUID defenseId);
    Optional<StoredTranscript> find(UUID defenseId, UUID reportId);
    record StoredTranscript(TranscriptReport report, String text) {}
}
