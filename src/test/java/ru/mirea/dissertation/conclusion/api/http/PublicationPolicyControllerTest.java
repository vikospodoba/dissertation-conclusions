package ru.mirea.dissertation.conclusion.api.http;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;

class PublicationPolicyControllerTest {
    @Test void olderClientDoesNotSilentlyDeleteSavedPublicationTable() {
        var fixture=new Fixture();
        fixture.controller.save(fixture.id,request(""));
        var edit=ArgumentCaptor.forClass(Edit.class);verify(fixture.projects).save(eq(fixture.id),edit.capture());
        assertThat(edit.getValue().policy().publicationRules()).containsExactly(fixture.rule);
        assertThat(edit.getValue().policy().publicationListComplete()).isTrue();
    }
    @Test void explicitNewTableAndCompletenessAreMappedIntoApplicationContract() {
        var fixture=new Fixture();
        fixture.controller.save(fixture.id,request("""
                ,"publicationListComplete":false,"publicationRules":[{"id":"new","label":"Новая таблица",
                "categories":["JOURNAL","MONOGRAPH"],"minimum":3,"applicability":"UNKNOWN",
                "applicabilityReason":"","basis":"Тестовые данные"}]
                """));
        var edit=ArgumentCaptor.forClass(Edit.class);verify(fixture.projects).save(eq(fixture.id),edit.capture());
        assertThat(edit.getValue().policy().publicationListComplete()).isFalse();
        assertThat(edit.getValue().policy().publicationRules()).singleElement().satisfies(r->{
            assertThat(r.id()).isEqualTo("new");assertThat(r.categories()).containsExactly("JOURNAL","MONOGRAPH");
            assertThat(r.minimum()).isEqualTo(3);assertThat(r.applicability()).isEqualTo("UNKNOWN");
        });
    }
    @Test void keepsBothMappingSourceVersionsWhenSavingThroughController() {
        var fixture=new Fixture();var base=request("");
        var mapping=new ConclusionProjectController.MappingRequest("Положение","document.abstract.propositions","Пункт паспорта",
                "document.passport.passportPoint.1","Исходное значение","source-fp","passport-fp",true);
        fixture.controller.save(fixture.id,new ConclusionProjectController.SaveRequest(base.expectedVersion(),base.actor(),base.reason(),base.facts(),base.sections(),base.publications(),List.of(mapping),base.policy(),base.meeting()));
        var edit=ArgumentCaptor.forClass(Edit.class);verify(fixture.projects).save(eq(fixture.id),edit.capture());
        assertThat(edit.getValue().specialtyMappings()).singleElement().satisfies(m->{
            assertThat(m.passportSourceKey()).isEqualTo(mapping.passportSourceKey());
            assertThat(m.sourceValue()).isEqualTo(mapping.sourceValue());
            assertThat(m.sourceFingerprint()).isEqualTo(mapping.sourceFingerprint());
            assertThat(m.passportFingerprint()).isEqualTo(mapping.passportFingerprint());
            assertThat(m.confirmed()).isTrue();
        });
    }
    @Test void oldClientDoesNotDropPinnedSourcesOfAnUnchangedMapping() {
        var fixture=new Fixture();var p=fixture.projects.current(fixture.id);
        var saved=new Mapping("Положение","document.abstract.propositions","Пункт паспорта","document.passport.passportPoint.1","Исходное значение","source-fp","passport-fp",true);
        when(fixture.projects.current(fixture.id)).thenReturn(new Project(p.defenseId(),p.snapshotId(),p.cardRevision(),p.version(),p.status(),p.actor(),p.savedAt(),p.reason(),p.templateVersion(),p.facts(),p.sections(),p.publications(),List.of(saved),p.policy(),p.meeting()));
        var base=request("");
        var legacy=new ConclusionProjectController.MappingRequest(saved.statement(),saved.sourceKey(),saved.passportPoint(),null,null,null,null,null);
        fixture.controller.save(fixture.id,new ConclusionProjectController.SaveRequest(base.expectedVersion(),base.actor(),base.reason(),base.facts(),base.sections(),base.publications(),List.of(legacy),base.policy(),base.meeting()));
        var edit=ArgumentCaptor.forClass(Edit.class);verify(fixture.projects).save(eq(fixture.id),edit.capture());
        assertThat(edit.getValue().specialtyMappings()).containsExactly(saved);
    }
    private ConclusionProjectController.SaveRequest request(String extraPolicyFields) {
        return JsonMapper.builder().build().readValue("""
                {"expectedVersion":5,"actor":"Проверяющий","reason":"Тест","facts":[],"sections":[],"publications":[],"specialtyMappings":[],
                 "policy":{"minimumPublications":null,"quorumNumerator":2,"quorumDenominator":3,"voteNumerator":2,"voteDenominator":3,
                 "confirmed":true,"basis":"Тестовое основание"%s},
                 "meeting":{"members":[],"forVotes":null,"againstVotes":null,"invalidVotes":null,"rosterConfirmed":false,
                 "openVoteConfirmed":false,"remarks":"","responses":""}}
                """.formatted(extraPolicyFields),ConclusionProjectController.SaveRequest.class);
    }
    private static final class Fixture {
        final UUID id=UUID.randomUUID();
        final ConclusionProjects projects=mock(ConclusionProjects.class);
        final PublicationRule rule=new PublicationRule("old","Прежняя таблица",List.of("QUALIFYING"),2,"APPLIES","Тестовая защита","Тестовые данные");
        final ConclusionProjectController controller=new ConclusionProjectController(projects);
        Fixture() {
            var policy=new Policy("saved",null,2,3,2,3,true,"Тестовое основание",List.of(rule),true);
            when(projects.current(id)).thenReturn(new Project(id,UUID.randomUUID(),0,5,"DRAFT","Автор",Instant.EPOCH,"","working",
                    List.of(),List.of(),List.of(),List.of(),policy,new Meeting(List.of(),null,null,null,false,false,"","")));
        }
    }
}
