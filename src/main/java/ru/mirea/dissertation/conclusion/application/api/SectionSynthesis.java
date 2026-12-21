package ru.mirea.dissertation.conclusion.application.api;

import java.time.Instant;
import java.util.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;

/** Asynchronous local generation. READY is a proposal, never a human confirmation. */
public interface SectionSynthesis {
    ModelStatus modelStatus();
    Job enqueue(UUID defenseId, UUID requestKey, String sectionId, int expectedVersion, String actor, String reason);
    List<Job> list(UUID defenseId);
    Detail find(UUID defenseId, UUID jobId);
    Job retry(UUID defenseId, UUID jobId);
    Project apply(UUID defenseId, UUID jobId, String actor, String reason, boolean replaceManual);
    byte[] previewDocx(UUID defenseId, int expectedVersion);
    void runNext();
    void recoverInterrupted();

    record ModelStatus(boolean available, String model, String digest, String message) {}
    record Verification(int index, String verdict, String reason) {}
    record Issue(String code, String message, int claimIndex) {}
    record Draft(List<SynthesizedClaim> claims, List<String> notes, List<Verification> verification,
                 List<Issue> issues, String model, String modelDigest, String promptVersion, long durationMillis) {
        public Draft {
            claims = List.copyOf(claims); notes = List.copyOf(notes); verification = List.copyOf(verification); issues = List.copyOf(issues);
        }
    }
    record Job(UUID id, UUID defenseId, UUID requestKey, String requestHash, String sectionId, int expectedVersion,
               String state, int attempts, String actor, String reason, Instant createdAt, Instant startedAt,
               Instant finishedAt, Integer resultVersion, String error) {}
    record Detail(Job job, SynthesisInput input, Draft draft) {}
}
