package ru.mirea.dissertation.conclusion.application.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Standalone preparation workflow. The local operator supplies the actor name for the revision journal. */
public interface ConclusionProjects {
    List<RegistryEntry> list(String query, int offset, int limit);
    record RegistryEntry(ru.mirea.dissertation.defense.application.api.DefenseResult defense, String status, Integer projectVersion) {}
    Project current(UUID defenseId);
    Project version(UUID defenseId, int version);
    List<Revision> history(UUID defenseId);
    Project generate(UUID defenseId, UUID snapshotId, int expectedVersion, String actor, String reason);
    Project save(UUID defenseId, Edit edit);
    Project transition(UUID defenseId, int expectedVersion, String action, String actor, String reason);
    Project acceptOffline(UUID defenseId, int expectedVersion, String actor, String reason, String filename, byte[] content, boolean confirmed);
    Project selectTemplate(UUID defenseId, UUID templateId, int expectedVersion, String actor, String reason);
    Project selectRegistry(UUID defenseId, UUID registryId, int expectedVersion, String actor, String reason);
    Project detachRegistry(UUID defenseId, int expectedVersion, String actor, String reason);
    Project prepareSection(UUID defenseId, String sectionId, int expectedVersion, String actor, String reason, boolean replaceManual);
    List<String> segmentText(String text);
    SynthesisInput synthesisInput(UUID defenseId, String sectionId, int expectedVersion);
    Project applySynthesis(UUID defenseId, String sectionId, int expectedVersion, UUID runId, List<SynthesizedClaim> claims,
                           String generatorVersion, String actor, String reason, boolean replaceManual);
    List<Finding> checks(UUID defenseId);
    CheckReport checkReport(UUID defenseId, int expectedVersion);
    MappingSuggestions mappingSuggestions(UUID defenseId, int expectedVersion, String passportDocumentId);
    TranscriptReport compareTranscript(UUID defenseId, String transcript);
    List<TranscriptReport> transcriptReports(UUID defenseId);
    String transcriptSource(UUID defenseId, UUID reportId);
    byte[] docx(UUID defenseId, int version);
    DefenseCard exportCard(UUID defenseId, int version);
    record DefenseCard(UUID defenseId, int projectVersion, Instant exportedAt,
                       ru.mirea.dissertation.defense.application.api.DefenseResult defense,
                       Project project, ru.mirea.dissertation.documents.application.api.DefenseExtractions.Snapshot documents,
                       ru.mirea.dissertation.documents.application.api.CardCorrections.Result currentCardCorrections,
                       List<Revision> projectHistory,List<ru.mirea.dissertation.templates.application.api.TemplateCatalog.Entry> templateChain) {
        public DefenseCard { projectHistory = List.copyOf(projectHistory);templateChain=templateChain==null?List.of():List.copyOf(templateChain); }
    }

    record Source(UUID snapshotId, String documentId, String sha256, String filename, int page,
                  String quote, String method) {}
    record Fact(String key, String label, String value, String inputValue, boolean manual, boolean confirmed,
                String fingerprint, List<Source> sources, String confirmedBy, Instant confirmedAt) {
        public Fact { sources = List.copyOf(sources); }
    }
    record ClaimBasis(String factKey, String fingerprint, String value, List<Source> sources) {
        public ClaimBasis { sources = List.copyOf(sources); }
    }
    record Claim(String id, String text, String origin, boolean confirmed, List<ClaimBasis> bases,
                 String actor, Instant savedAt, String generatorVersion) {
        public Claim { bases = List.copyOf(bases); }
    }
    record Section(String id, String title, String text, boolean manual, boolean confirmed, List<String> bases, List<Claim> claims) {
        public Section { bases = List.copyOf(bases); claims = claims == null ? List.of() : List.copyOf(claims); }
        public Section(String id, String title, String text, boolean manual, boolean confirmed, List<String> bases) {
            this(id, title, text, manual, confirmed, bases, List.of());
        }
    }
    record Publication(String id, String citation, String category, String sourceKey, boolean verified) {}
    record Mapping(String statement, String sourceKey, String passportPoint, String passportSourceKey,
                   String sourceValue, String sourceFingerprint, String passportFingerprint, Boolean confirmed) {
        public Mapping {
            passportSourceKey = passportSourceKey == null ? "" : passportSourceKey;
            sourceValue = sourceValue == null ? "" : sourceValue;
            sourceFingerprint = sourceFingerprint == null ? "" : sourceFingerprint;
            passportFingerprint = passportFingerprint == null ? "" : passportFingerprint;
            confirmed = Boolean.TRUE.equals(confirmed);
        }
        public Mapping(String statement, String sourceKey, String passportPoint) {
            this(statement, sourceKey, passportPoint, "", "", "", "", false);
        }
    }
    record MappingSuggestion(Mapping mapping, List<String> sharedTerms, List<Source> statementSources, List<Source> passportSources) {
        public MappingSuggestion {
            sharedTerms = List.copyOf(sharedTerms); statementSources = List.copyOf(statementSources); passportSources = List.copyOf(passportSources);
        }
    }
    record UnmatchedStatement(String statement, String sourceKey, List<Source> sources) {
        public UnmatchedStatement { sources = List.copyOf(sources); }
    }
    record MappingSuggestions(UUID defenseId, int projectVersion, UUID snapshotId, String algorithmVersion,
                              String passportDocumentId, List<MappingSuggestion> suggestions,
                              List<String> unmatchedSourceKeys, List<Finding> findings, List<UnmatchedStatement> unmatchedStatements) {
        public MappingSuggestions {
            suggestions = List.copyOf(suggestions); unmatchedSourceKeys = List.copyOf(unmatchedSourceKeys); findings = List.copyOf(findings);
            unmatchedStatements = List.copyOf(unmatchedStatements);
        }
    }
    record Member(String name, boolean present) {}
    record Meeting(List<Member> members, Integer forVotes, Integer againstVotes, Integer invalidVotes,
                   boolean rosterConfirmed, boolean openVoteConfirmed, String remarks, String responses) {
        public Meeting { members = List.copyOf(members); }
    }
    record PublicationRule(String id, String label, List<String> categories, Integer minimum,
                           String applicability, String applicabilityReason, String basis) {
        public PublicationRule { categories = categories == null ? List.of() : List.copyOf(categories); }
    }
    record Policy(String version, Integer minimumPublications, int quorumNumerator, int quorumDenominator,
                  int voteNumerator, int voteDenominator, boolean confirmed, String basis,
                  List<PublicationRule> publicationRules, Boolean publicationListComplete,
                  ru.mirea.dissertation.checks.application.api.CheckRegistry.Version registryVersion) {
        public Policy {
            publicationRules = publicationRules == null ? List.of() : List.copyOf(publicationRules);
            publicationListComplete = Boolean.TRUE.equals(publicationListComplete);
        }
        public Policy(String version,Integer minimumPublications,int quorumNumerator,int quorumDenominator,int voteNumerator,int voteDenominator,
                      boolean confirmed,String basis,List<PublicationRule> publicationRules,Boolean publicationListComplete){
            this(version,minimumPublications,quorumNumerator,quorumDenominator,voteNumerator,voteDenominator,confirmed,basis,publicationRules,publicationListComplete,null);
        }
        public Policy(String version, Integer minimumPublications, int quorumNumerator, int quorumDenominator,
                      int voteNumerator, int voteDenominator, boolean confirmed, String basis) {
            this(version, minimumPublications, quorumNumerator, quorumDenominator, voteNumerator, voteDenominator,
                    confirmed, basis, List.of(), false);
        }
    }
    record Project(UUID defenseId, UUID snapshotId, int cardRevision, int version, String status,
                   String actor, Instant savedAt, String reason, String templateVersion,
                   List<Fact> facts, List<Section> sections, List<Publication> publications,
                   List<Mapping> specialtyMappings, Policy policy, Meeting meeting) {
        public Project {
            facts = List.copyOf(facts); sections = List.copyOf(sections);
            publications = List.copyOf(publications); specialtyMappings = List.copyOf(specialtyMappings);
        }
    }
    record FactEdit(String key, String value, boolean confirmed) {}
    record ClaimEdit(String id, String text, boolean confirmed, List<String> bases) {}
    record SynthesisSource(String id, String factKey, String label, boolean confirmed, Source source) {}
    record Citation(String sourceId, String quote) {}
    record SynthesizedClaim(String text, List<Citation> citations) {
        public SynthesizedClaim { citations = citations == null ? List.of() : List.copyOf(citations); }
    }
    record SynthesisInput(UUID defenseId, int projectVersion, UUID snapshotId, int cardRevision,
                          String sectionId, String sectionTitle, boolean manual, List<SynthesisSource> sources, String inputHash) {
        public SynthesisInput { sources = List.copyOf(sources); }
    }
    record SectionEdit(String id, String text, boolean confirmed, List<String> bases, List<ClaimEdit> claims) {
        public SectionEdit(String id, String text, boolean confirmed, List<String> bases) { this(id, text, confirmed, bases, null); }
    }
    record Edit(int expectedVersion, String actor, String reason, List<FactEdit> facts,
                List<SectionEdit> sections, List<Publication> publications, List<Mapping> specialtyMappings,
                Policy policy, Meeting meeting) {}
    record Revision(int version, String status, Instant savedAt, String actor, String reason, UUID snapshotId) {}
    record PublicationCalculation(String ruleId, List<String> categories, Integer minimum, int counted,
                                  List<String> countedPublicationIds, List<String> uncertainPublicationIds,
                                  boolean listComplete, String applicability, String applicabilityReason,
                                  String basis, String inputHash, List<Publication> inputs) {
        public PublicationCalculation {
            categories = List.copyOf(categories); countedPublicationIds = List.copyOf(countedPublicationIds);
            uncertainPublicationIds = List.copyOf(uncertainPublicationIds);
            inputs = List.copyOf(inputs);
        }
    }
    record Finding(String code, String status, String message, List<String> fields, String ruleVersion,
                   PublicationCalculation calculation) {
        public Finding { fields = List.copyOf(fields); }
        public Finding(String code, String status, String message, List<String> fields, String ruleVersion) {
            this(code, status, message, fields, ruleVersion, null);
        }
    }
    record CheckReport(UUID defenseId, int projectVersion, UUID snapshotId, int cardRevision, Policy policy,
                       List<Finding> findings, List<Fact> facts, List<Mapping> specialtyMappings,
                       List<ru.mirea.dissertation.checks.application.api.CheckRegistry.Result> registryResults,
                       List<ru.mirea.dissertation.templates.application.api.TemplateCatalog.Entry> templateChain) {
        public CheckReport { findings = List.copyOf(findings); facts = List.copyOf(facts); specialtyMappings = List.copyOf(specialtyMappings);
            registryResults=registryResults==null?List.of():List.copyOf(registryResults);templateChain=templateChain==null?List.of():List.copyOf(templateChain); }
        public CheckReport(UUID defenseId,int projectVersion,UUID snapshotId,int cardRevision,Policy policy,List<Finding> findings,List<Fact> facts,List<Mapping> specialtyMappings){
            this(defenseId,projectVersion,snapshotId,cardRevision,policy,findings,facts,specialtyMappings,List.of(),List.of());
        }
        public CheckReport(UUID defenseId, int projectVersion, UUID snapshotId, int cardRevision, Policy policy, List<Finding> findings, List<Fact> facts) {
            this(defenseId, projectVersion, snapshotId, cardRevision, policy, findings, facts, List.of());
        }
    }
    record TranscriptFragment(int start, int end, String quote) {}
    record TranscriptComparison(String key, String label, String recordedValue, String status, String message, List<TranscriptFragment> fragments) {
        public TranscriptComparison { fragments = List.copyOf(fragments); }
    }
    record TranscriptReport(UUID id, UUID defenseId, int acceptedVersion, Instant createdAt,
                            String transcriptSha256, List<Finding> findings, List<TranscriptComparison> comparisons) {
        public TranscriptReport { findings = List.copyOf(findings); comparisons = comparisons == null ? List.of() : List.copyOf(comparisons); }
        public TranscriptReport(UUID id, UUID defenseId, int acceptedVersion, Instant createdAt, String transcriptSha256, List<Finding> findings) {
            this(id, defenseId, acceptedVersion, createdAt, transcriptSha256, findings, List.of());
        }
    }
}
