package ru.mirea.dissertation.conclusion.application.usecase;

import static org.assertj.core.api.Assertions.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.documents.application.api.*;

class SpecialtyMappingsTest {
    private final UUID defense=UUID.randomUUID(), snapshotId=UUID.randomUUID();
    private final String statement="1. Разработана обработка сигналов антенных решёток.";
    private final String point="1. Обработка сигналов антенных решёток.";
    private final String code="2.2.6. Тестовая специальность";
    private final Fact a=fact("document.abstract.propositions",statement,"abstract","sha-a");
    private final Fact b=fact("document.passport.passportPoint.1",point,"passport","sha-p");
    private final Fact specialty=fact("document.passport.passportSpecialty",code,"passport","sha-p");
    private final Fact identity=new Fact("identity.specialty","Специальность",code,code,false,true,"identity",List.of(),"Автор",Instant.EPOCH);
    private final List<Fact> inputs=List.of(a,b,specialty,identity);
    private final DefenseExtractions.Snapshot snapshot=new DefenseExtractions.Snapshot(snapshotId,defense,1,Instant.EPOCH,"test",
            new ExtractDocuments.Card("REVIEW",List.of(doc("abstract","sha-a","ABSTRACT",statement),doc("passport","sha-p","SPECIALTY_PASSPORT",point+"\n"+code)),Map.of(),Map.of()));

    @Test void proposesLiteralUnconfirmedLinksWithBothSourcesAndNoProjectMutation() {
        var p=project(inputs,List.of());
        var report=SpecialtyMappings.suggest(p,snapshot,"passport");
        assertThat(report.projectVersion()).isEqualTo(p.version());
        assertThat(report.suggestions()).singleElement().satisfies(s->{
            assertThat(s.mapping().statement()).isEqualTo(statement);
            assertThat(s.mapping().passportPoint()).isEqualTo(point);
            assertThat(s.mapping().confirmed()).isFalse();
            assertThat(s.sharedTerms()).contains("сигналов","антенных");
            assertThat(s.statementSources()).containsExactlyElementsOf(a.sources());
            assertThat(s.passportSources()).containsExactlyElementsOf(b.sources());
        });
        assertThat(report.findings()).anyMatch(f->f.code().equals("LEXICAL_SHORTLIST"));
        assertThat(p.specialtyMappings()).isEmpty();
    }
    @Test void requiresHumanReviewAndRejectsChangedSourceEvenWhenRawFingerprintWasRetained() {
        var suggested=SpecialtyMappings.suggest(project(inputs,List.of()),snapshot,"passport").suggestions().getFirst().mapping();
        assertThat(checks(inputs,suggested)).anyMatch(f->f.code().equals("SPECIALTY_MAPPING_REVIEW"));
        var accepted=confirm(suggested);
        assertThat(checks(inputs,accepted)).singleElement().satisfies(f->assertThat(f.status()).isEqualTo("PASS"));
        var changed=new Fact(a.key(),a.label(),"Иная формулировка",a.inputValue(),true,true,a.fingerprint(),a.sources(),"Автор",Instant.EPOCH);
        var fresh=List.of(changed,b,specialty,identity);
        assertThat(SpecialtyMappings.invalidate(List.of(accepted),fresh).getFirst().confirmed()).isFalse();
        assertThat(checks(fresh,accepted)).anyMatch(f->f.code().equals("SPECIALTY_STATEMENT_QUOTE"));
        assertThat(checks(fresh,accepted)).anyMatch(f->f.code().equals("SPECIALTY_MAPPING_REVIEW"));
    }
    @Test void refusesUnrelatedOrAmbiguousPassportCodeRatherThanGuessingSpecialty() {
        for(String value:List.of("2.2.7. Другая специальность","2.2.6. и 2.2.7.")){
            var other=new Fact(specialty.key(),specialty.label(),value,specialty.inputValue(),true,true,specialty.fingerprint(),specialty.sources(),"Автор",Instant.EPOCH);
            var report=SpecialtyMappings.suggest(project(List.of(a,b,other,identity),List.of()),snapshot,"passport");
            assertThat(report.suggestions()).isEmpty();
            assertThat(report.findings()).anyMatch(f->f.code().equals("SPECIALTY_PASSPORT_CODE"));
        }
    }
    @Test void noTermOverlapDoesNotBecomeAConclusionOfNoncompliance() {
        String text="1. Оптические волокна и лазерные источники.";
        var other=new Fact(b.key(),b.label(),text,b.inputValue(),true,true,b.fingerprint(),b.sources(),"Автор",Instant.EPOCH);
        var report=SpecialtyMappings.suggest(project(List.of(a,other,specialty,identity),List.of()),snapshot,"passport");
        assertThat(report.suggestions()).isEmpty();assertThat(report.unmatchedSourceKeys()).containsExactly(a.key());
        assertThat(report.findings()).noneMatch(f->f.status().equals("FAIL"));
    }
    @Test void unsupportedSourcesAndLegacyFreeTextCannotPassAsVerifiedMapping() {
        var legacy=JsonMapper.builder().build().readValue("{\"statement\":\"Положение\",\"sourceKey\":\"identity.specialty\",\"passportPoint\":\"Пункт 1\"}",Mapping.class);
        assertThat(legacy.confirmed()).isFalse();
        assertThat(checks(inputs,legacy)).anyMatch(f->f.code().equals("SPECIALTY_MAPPING_SOURCE"));
        var invalid=new Mapping(statement,a.key(),code,identity.key(),a.value(),a.fingerprint(),identity.fingerprint(),true);
        assertThat(checks(inputs,invalid)).anyMatch(f->f.code().equals("SPECIALTY_PASSPORT_CODE"));
        var missingQuote=new Fact(a.key(),a.label(),a.value(),a.inputValue(),false,true,a.fingerprint(),List.of(),"Автор",Instant.EPOCH);
        assertThat(SpecialtyMappings.suggest(project(List.of(missingQuote,b,specialty,identity),List.of()),snapshot,"passport").suggestions()).isEmpty();
    }
    @Test void splitsNumberedStatementsBeforeMatchingAndKeepsCrossPageContinuation() {
        String first="Положения на защиту:\n1. Обработка сигналов\nантенных решёток.\n2. Цифровые устройства\n";
        String second="и приёмники сигналов.";
        assertThat(ru.mirea.dissertation.conclusion.domain.PassportMatcher.statements(first+second)).containsExactly(
                "1. Обработка сигналов антенных решёток.","2. Цифровые устройства и приёмники сигналов.");
    }
    @Test void reportsEachUnmatchedStatementEvenWhenAnotherStatementFromSameFieldHasCandidates() {
        String raw="Положения на защиту:\n1. Обработка сигналов антенных решёток.\n2. Оптические волокна и лазерные источники.";
        String normalized=raw.replaceAll("\\s+"," ");
        var source=new Source(snapshotId,"abstract","sha-a","abstract.pdf",1,raw,"PDF_TEXT");
        var propositions=new Fact(a.key(),a.label(),normalized,normalized,false,true,a.fingerprint(),List.of(source),"Автор",Instant.EPOCH);
        var current=new DefenseExtractions.Snapshot(snapshotId,defense,1,Instant.EPOCH,"test",new ExtractDocuments.Card("REVIEW",List.of(doc("abstract","sha-a","ABSTRACT",raw),doc("passport","sha-p","SPECIALTY_PASSPORT",point+"\n"+code)),Map.of(),Map.of()));
        var result=SpecialtyMappings.suggest(project(List.of(propositions,b,specialty,identity),List.of()),current,"passport");
        assertThat(result.suggestions()).singleElement().satisfies(s->assertThat(s.mapping().statement()).startsWith("1."));
        assertThat(result.unmatchedStatements()).singleElement().satisfies(s->{assertThat(s.statement()).startsWith("2.");assertThat(s.sources()).containsExactly(source);});
        assertThat(result.unmatchedSourceKeys()).containsExactly(a.key());
    }
    private Mapping confirm(Mapping m){return new Mapping(m.statement(),m.sourceKey(),m.passportPoint(),m.passportSourceKey(),m.sourceValue(),m.sourceFingerprint(),m.passportFingerprint(),true);}
    private List<Finding> checks(List<Fact> facts,Mapping mapping){var index=new HashMap<String,Fact>();facts.forEach(f->index.put(f.key(),f));return SpecialtyMappings.inspect(project(facts,List.of(mapping)),index,snapshot);}
    private Fact fact(String key,String text,String document,String hash){return new Fact(key,key,text,text,false,true,key+"-fp",List.of(new Source(snapshotId,document,hash,document+".pdf",1,text,"PDF_TEXT")),"Автор",Instant.EPOCH);}
    private ExtractDocuments.Document doc(String id,String hash,String kind,String text){return new ExtractDocuments.Document(id,id+".pdf",hash,kind,"READ",false,List.of(),Map.of(),List.of(new ExtractDocuments.PageText(1,text,"","PDF_TEXT")),List.of());}
    private Project project(List<Fact> facts,List<Mapping> mappings){return new Project(defense,snapshotId,0,1,"DRAFT","Автор",Instant.EPOCH,"","working",facts,List.of(),List.of(),mappings,new Policy("test",0,2,3,2,3,true,"Тест"),new Meeting(List.of(),null,null,null,false,false,"",""));}
}
