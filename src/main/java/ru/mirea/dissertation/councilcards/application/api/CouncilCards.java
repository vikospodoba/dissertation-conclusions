package ru.mirea.dissertation.councilcards.application.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Versioned pre-meeting cards bound to the supplied council field map. */
public interface CouncilCards {
    Profile profile();
    List<Sample> samples();
    Card current(UUID defenseId);
    List<Card> history(UUID defenseId);
    Card generate(UUID defenseId, UUID snapshotId, int expectedVersion, String actor);
    Card save(UUID defenseId, Edit edit);
    Card addRecord(UUID defenseId, int expectedVersion, String group, String actor);
    Card importSections(UUID defenseId, int expectedVersion, String actor);
    Card removeRecord(UUID defenseId, int expectedVersion, String group, String instance, String actor);
    List<Finding> checks(UUID defenseId);
    byte[] docx(UUID defenseId, int version);

    record Field(String code,String group,String label,String sources,String method,String requirement,String rule,String target,String missing) {}
    record SourceType(String code,String label,String applicability,String description) {}
    record Note(String label,String store,String usage) {}
    record Profile(String councilCode,String version,String title,String scope,String degree,String scienceBranch,
                   String approval,List<Field> fields,List<SourceType> sources,List<Note> notes,String sourceSha256) {}
    record Link(String label,String url) {}
    record Sample(String id,String title,List<Link> documents) {}
    record Source(UUID snapshotId,String documentId,String sha256,String filename,int page,String quote,String method,String issue) {}
    record Candidate(String value,List<Source> sources) { public Candidate {sources=List.copyOf(sources);} }
    record Cell(String key,String code,String instance,String instanceLabel,String value,String inputValue,
                List<Candidate> candidates,boolean manual,boolean confirmed,String applicability,
                String fingerprint,String actor,Instant savedAt,boolean detached) {
        public Cell {candidates=List.copyOf(candidates);}
    }
    record Card(UUID defenseId,UUID snapshotId,int version,String mapVersion,String actor,Instant savedAt,
                UUID templateId,boolean reviewListComplete,boolean publicationListComplete,List<Cell> cells) {
        public Card {cells=List.copyOf(cells);}
    }
    record Change(String key,String value,boolean confirmed,String applicability,List<Source> sources) {}
    record Edit(int expectedVersion,String actor,boolean reviewListComplete,boolean publicationListComplete,List<Change> changes) {}
    record Finding(String key,String code,String status,String message) {}
}
