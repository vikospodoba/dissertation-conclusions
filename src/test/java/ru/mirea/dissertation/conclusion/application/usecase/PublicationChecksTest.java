package ru.mirea.dissertation.conclusion.application.usecase;

import static org.assertj.core.api.Assertions.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.documents.application.api.*;

class PublicationChecksTest {
    private final UUID defense = UUID.randomUUID(), snapshotId = UUID.randomUUID();
    private final Source source = new Source(snapshotId, "abstract", "sha", "abstract.pdf", 2, "Библиографический список", "PDF_TEXT");
    private final Fact fact = new Fact("publications", "Публикации", "Библиографический список", "Библиографический список", false,
            true, "fingerprint", List.of(source), "Проверяющий", Instant.EPOCH);
    private final DefenseExtractions.Snapshot snapshot = new DefenseExtractions.Snapshot(snapshotId, defense, 1, Instant.EPOCH, "test",
            new ExtractDocuments.Card("REVIEW", List.of(new ExtractDocuments.Document("abstract", "abstract.pdf", "sha", "ABSTRACT", "READ", false,
                    List.of(), Map.of(), List.of(new ExtractDocuments.PageText(2, "Библиографический список", null, "PDF_TEXT")), List.of())), Map.of(), Map.of()));

    @Test void producesFourOutcomesWithInputsVersionAndSourceLinks() {
        var rules = List.of(rule("met", List.of("JOURNAL"), 1, "APPLIES"), rule("failed", List.of("JOURNAL"), 2, "APPLIES"),
                rule("unknown", List.of("JOURNAL"), null, "APPLIES"), rule("excluded", List.of("OTHER"), 9, "NOT_APPLICABLE"));
        var publications = List.of(pub("a", "Статья А", "JOURNAL", true), pub("b", "Доклад Б", "OTHER", true));
        var results = inspect(policy(rules, true, true), publications);
        assertThat(results).extracting(Finding::status).containsExactly("PASS", "FAIL", "INSUFFICIENT_DATA", "NOT_APPLICABLE");
        assertThat(results).allSatisfy(f -> {
            assertThat(f.ruleVersion()).isEqualTo("pinned-version/publication-count-1");
            assertThat(f.fields()).containsExactly("publications");
            assertThat(f.calculation().inputs()).containsExactlyElementsOf(publications);
            assertThat(f.calculation().basis()).isEqualTo("Тестовая таблица, не норматив");
            assertThat(f.calculation().inputHash()).matches("[0-9a-f]{64}");
        });
        assertThat(results.getFirst().calculation().countedPublicationIds()).containsExactly("a");
        assertThat(results.get(1).calculation().counted()).isEqualTo(1);
    }

    @Test void incompleteListOrUncheckedEntryCannotBeReportedAsFailed() {
        var rules=List.of(rule("min",List.of("JOURNAL"),2,"APPLIES"));
        assertThat(inspect(policy(rules,false,true),List.of(pub("a","Статья А","JOURNAL",true))).getFirst().status()).isEqualTo("INSUFFICIENT_DATA");
        var results=inspect(policy(rules,true,true),List.of(pub("a","Статья А","JOURNAL",true),pub("b","Статья Б","JOURNAL",false)));
        assertThat(results).anyMatch(f->f.code().equals("PUBLICATION_REVIEW"));
        assertThat(results.getLast().status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(results.getLast().calculation().uncertainPublicationIds()).containsExactly("b");
        assertThat(inspect(policy(List.of(rule("min",List.of("JOURNAL"),1,"APPLIES")),false,true),List.of(pub("a","Статья А","JOURNAL",true))).getFirst().status()).isEqualTo("PASS");
    }

    @Test void detectsDuplicatesWithoutThresholdAndConflictingCategoriesCannotContribute() {
        var publications=List.of(pub("a","Статья А, 2026","JOURNAL",true),pub("b","СТАТЬЯ А 2026","OTHER",true));
        var results=inspect(policy(List.of(rule("min",List.of("JOURNAL"),null,"APPLIES")),true,true),publications);
        assertThat(results).anyMatch(f->f.code().equals("DUPLICATE_PUBLICATION"));
        assertThat(results.getLast().calculation().counted()).isZero();
        assertThat(results.getLast().calculation().uncertainPublicationIds()).containsExactly("a","b");
        results=inspect(policy(List.of(rule("min",List.of("JOURNAL"),2,"APPLIES")),true,true),
                List.of(pub("a","Статья А, 2026","JOURNAL",true),pub("b","СТАТЬЯ А 2026","JOURNAL",true)));
        assertThat(results.getLast().calculation().counted()).isEqualTo(1);
        assertThat(results.getLast().status()).isEqualTo("FAIL");
    }

    @Test void missingQuoteOrUnknownApplicabilityAndUnconfirmedRulesRequireData() {
        var badFact=new Fact(fact.key(),fact.label(),fact.value(),fact.inputValue(),false,true,fact.fingerprint(),List.of(),"Автор",Instant.EPOCH);
        var p=project(policy(List.of(rule("min",List.of("JOURNAL"),1,"APPLIES")),true,true),List.of(pub("a","Статья","JOURNAL",true)));
        var findings=PublicationChecks.inspect(p,Map.of(badFact.key(),badFact),snapshot);
        assertThat(findings).anyMatch(f->f.code().equals("PUBLICATION_REVIEW"));
        assertThat(findings.getLast().status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(inspect(policy(List.of(rule("min",List.of("JOURNAL"),0,"UNKNOWN")),true,true),List.of()).getFirst().status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(inspect(policy(List.of(rule("min",List.of("JOURNAL"),0,"NOT_APPLICABLE")),true,false),List.of()).getFirst().status()).isEqualTo("INSUFFICIENT_DATA");
    }

    @Test void policyContentAndInputChangesHaveSeparateReproducibleFingerprints() {
        var p=policy(List.of(rule("min",List.of("JOURNAL"),1,"APPLIES")),false,true);
        var complete=policy(p.publicationRules(),true,true);
        assertThat(PublicationChecks.version(p)).isEqualTo(PublicationChecks.version(complete));
        assertThat(PublicationChecks.version(p)).isNotEqualTo(PublicationChecks.version(policy(List.of(rule("min",List.of("JOURNAL"),2,"APPLIES")),false,true)));
        var input=List.of(pub("a","Статья","JOURNAL",true));
        var first=inspect(p,input).getFirst().calculation().inputHash();
        assertThat(first).isEqualTo(inspect(p,input).getFirst().calculation().inputHash());
        assertThat(first).isNotEqualTo(inspect(complete,input).getFirst().calculation().inputHash());
        assertThat(first).isNotEqualTo(inspect(p,List.of(pub("a","Другая статья","JOURNAL",true))).getFirst().calculation().inputHash());
    }

    @Test void olderSavedPolicyDeserializesAndNewPolicyRoundTripsWithoutLosingRules() {
        var json=JsonMapper.builder().build();
        var old=json.readValue("""
                {"version":"old","minimumPublications":1,"quorumNumerator":2,"quorumDenominator":3,
                 "voteNumerator":2,"voteDenominator":3,"confirmed":true,"basis":"Тестовое основание"}
                """,Policy.class);
        assertThat(old.publicationRules()).isEmpty();assertThat(old.publicationListComplete()).isFalse();
        assertThat(inspect(old,List.of()).getFirst().status()).isEqualTo("INSUFFICIENT_DATA");
        var p=policy(List.of(rule("min",List.of("JOURNAL","MONOGRAPH"),2,"APPLIES")),true,true);
        assertThat(json.readValue(json.writeValueAsString(p),Policy.class)).isEqualTo(p);
    }

    @Test void invalidRulesAreRejectedBeforeSaving() {
        var r=rule("min",List.of("JOURNAL"),2,"APPLIES");
        assertThatThrownBy(()->PublicationChecks.validate(policy(List.of(r,r),true,true))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PublicationChecks.validate(policy(List.of(rule("min",List.of("lowercase"),2,"APPLIES")),true,true))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PublicationChecks.validate(policy(List.of(rule("min",List.of("JOURNAL"),-1,"APPLIES")),true,true))).isInstanceOf(IllegalArgumentException.class);
    }

    private PublicationRule rule(String id,List<String> categories,Integer minimum,String applies) {
        return new PublicationRule(id,id,categories,minimum,applies,"Тестовая степень и дата","Тестовая таблица, не норматив");
    }
    private Policy policy(List<PublicationRule> rules,boolean complete,boolean confirmed) {
        return new Policy("pinned-version",null,2,3,2,3,confirmed,"Тестовое общее основание",rules,complete);
    }
    private Publication pub(String id,String citation,String category,boolean verified) { return new Publication(id,citation,category,fact.key(),verified); }
    private List<Finding> inspect(Policy p,List<Publication> pubs) { return PublicationChecks.inspect(project(p,pubs),Map.of(fact.key(),fact),snapshot); }
    private Project project(Policy p,List<Publication> pubs) {
        return new Project(defense,snapshotId,0,1,"DRAFT","Автор",Instant.EPOCH,"","working",List.of(fact),List.of(),pubs,List.of(),p,
                new Meeting(List.of(),null,null,null,false,false,"",""));
    }
}
