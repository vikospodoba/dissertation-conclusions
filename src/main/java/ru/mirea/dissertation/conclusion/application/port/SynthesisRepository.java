package ru.mirea.dissertation.conclusion.application.port;

import java.util.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.SynthesisInput;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis.*;

public interface SynthesisRepository {
    Optional<Job> byRequest(UUID defenseId, UUID requestKey);
    Job enqueue(UUID defenseId, UUID requestKey, String requestHash, SynthesisInput input, String actor, String reason);
    Optional<Detail> find(UUID defenseId, UUID jobId);
    List<Job> list(UUID defenseId);
    Optional<Job> claim();
    void finish(UUID jobId, String state, Draft draft, String error);
    void applied(UUID jobId, int version);
    Job retry(UUID defenseId, UUID jobId);
    void recoverInterrupted();
}
