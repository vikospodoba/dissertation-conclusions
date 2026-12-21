package ru.mirea.dissertation.conclusion;

import static org.assertj.core.api.Assertions.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.conclusion.application.api.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.domain.StatementText;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("dev")
class StatementEvidenceTest {
    private static final String KEY="document.doc-1.novelty";
    private static final String TEXT="Предложен новый метод. Получено повышение точности на 15 процентов.";
    @Autowired ConclusionProjects projects;
    @Autowired CreateDefenseUseCase defenses;
    @Autowired ExtractionArchive archive;
    @Autowired JsonMapper json;

    @Test void segmentsSentencesWithoutBreakingInitialsDecimalsOrAbbreviations() {
        assertThat(StatementText.split("Н.М. Легкий предложил метод. Получено значение 1.5.\n1. Измерения описаны на рис. А. Метод проверен."))
                .containsExactly("Н.М. Легкий предложил метод.","Получено значение 1.5.","1. Измерения описаны на рис. А. Метод проверен.");
    }
    @Test void preparesOnlyConfirmedExactFragmentsAndRecordsTheirAddresses() {
        var p=confirmed();
        p=projects.prepareSection(p.defenseId(),"novelty",p.version(),"Секретарь","Сборка новизны",false);
        var section=section(p);
        assertThat(section.claims()).hasSize(2).allMatch(c->!c.confirmed()&&c.origin().equals("SOURCE_EXTRACT"));
        assertThat(section.text()).doesNotContain("Непроверенное");
        assertThat(section.claims().getFirst().bases().getFirst().sources().getFirst().page()).isEqualTo(7);
        assertThat(section.claims().getFirst().actor()).isEqualTo("Секретарь");
        assertThat(section.confirmed()).isFalse();
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("CLAIM_REVIEW")&&f.fields().contains("section.novelty"));
    }
    @Test void protectsManualTextAndOptimisticVersionBeforeReplacement() {
        var p=confirmed();
        p=edit(p,"Ручное уточнение",List.of(new ClaimEdit("own","Ручное уточнение",false,List.of(KEY))),false);
        var before=p;
        assertThatThrownBy(()->projects.prepareSection(before.defenseId(),"novelty",before.version(),"Секретарь","Новая сборка",false)).isInstanceOf(IllegalStateException.class);
        var replacement=projects.prepareSection(p.defenseId(),"novelty",p.version(),"Секретарь","Подтверждённая замена",true);
        assertThat(projects.version(p.defenseId(),p.version())).isEqualTo(p);
        assertThat(section(replacement).text()).contains("Предложен новый метод");
        assertThatThrownBy(()->projects.prepareSection(before.defenseId(),"novelty",before.version(),"Секретарь","Повтор",true)).isInstanceOf(ProjectConflict.class);
        assertThatThrownBy(()->projects.prepareSection(replacement.defenseId(),"evaluation",replacement.version(),"Секретарь","Вывод",true)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsUnbackedNumbersAndUnmappedSectionText() {
        var p=confirmed();
        p=edit(p,"Повышение точности на 99 процентов.",List.of(new ClaimEdit("number","Повышение точности на 99 процентов.",true,List.of(KEY))),true);
        assertThat(section(p).claims().getFirst().confirmed()).isFalse();
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("CLAIM_UNSUPPORTED_NUMBER")&&f.message().contains("99"));
        p=edit(p,"Здесь добавлен неразмеченный текст.",List.of(new ClaimEdit("number","Предложен новый метод.",true,List.of(KEY))),true);
        assertThat(section(p).confirmed()).isFalse();
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("SECTION_CLAIM_TEXT"));
    }
    @Test void invalidatesIndividualClaimWhenItsConfirmedFactChanges() {
        var p=confirmed();
        p=edit(p,"Предложен новый метод.",List.of(new ClaimEdit("stable","Предложен новый метод.",true,List.of(KEY))),true);
        assertThat(section(p).claims().getFirst().confirmed()).isTrue();
        var previous=p;
        p=projects.save(p.defenseId(),new Edit(p.version(),"Другой проверяющий","Исправлен источник",
                List.of(new FactEdit(KEY,"Иное подтверждённое значение",true)),List.of(),p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));
        assertThat(section(p).confirmed()).isFalse();
        assertThat(section(p).claims().getFirst().confirmed()).isFalse();
        assertThat(section(p).claims().getFirst().bases().getFirst().value()).isEqualTo(TEXT);
        assertThat(projects.checks(p.defenseId())).anyMatch(f->f.code().equals("CLAIM_STALE_BASIS"));
        assertThat(projects.version(p.defenseId(),previous.version())).isEqualTo(previous);
    }
    @Test void refusesAutomaticDraftWithoutConfirmedSourcesAndRetainsExtractedProvenanceOnSave() {
        var p=fixture();var initial=p;
        assertThatThrownBy(()->projects.prepareSection(initial.defenseId(),"novelty",initial.version(),"Секретарь","Сборка",false)).isInstanceOf(IllegalStateException.class);
        p=confirm(p);p=projects.prepareSection(p.defenseId(),"novelty",p.version(),"Секретарь","Сборка",false);
        var s=section(p);
        p=edit(p,s.text(),s.claims().stream().map(c->new ClaimEdit(c.id(),c.text(),true,c.bases().stream().map(ClaimBasis::factKey).toList())).toList(),true);
        assertThat(section(p).claims()).allMatch(c->c.origin().equals("SOURCE_EXTRACT")&&c.confirmed());
        assertThat(section(p).confirmed()).isTrue();
    }
    @Test void oldStoredSectionHasEmptyClaimsAndNewClaimsSurviveJsonAndDocx()throws Exception {
        var legacy=json.readValue("{\"id\":\"novelty\",\"title\":\"Новизна\",\"text\":\"Старый текст\",\"manual\":true,\"confirmed\":false,\"bases\":[]}",Section.class);
        assertThat(legacy.claims()).isEmpty();
        var p=confirmed();p=projects.prepareSection(p.defenseId(),"novelty",p.version(),"Секретарь","Сборка",false);
        assertThat(json.readValue(json.writeValueAsString(p),Project.class)).isEqualTo(p);
        var parts=new HashMap<String,String>();
        try(var zip=new ZipInputStream(new ByteArrayInputStream(projects.docx(p.defenseId(),p.version())))) {
            for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry())parts.put(entry.getName(),new String(zip.readAllBytes(),StandardCharsets.UTF_8));
        }
        assertThat(parts.get("word/document.xml")).contains("w:footnoteReference");
        assertThat(parts.get("word/footnotes.xml")).contains("Утверждение","source-extract-1","страница 7",section(p).claims().getFirst().id(),"требует проверки");
    }
    @Test void refusesSourceQuoteWhichIsNotOnTheArchivedPage() {
        var p=confirm(fixture(false));
        assertThatThrownBy(()->projects.prepareSection(p.defenseId(),"novelty",p.version(),"Секретарь","Сборка",false))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Цитата не найдена");
    }
    private Project edit(Project p,String text,List<ClaimEdit> claims,boolean confirmed) {
        return projects.save(p.defenseId(),new Edit(p.version(),"Секретарь","Редактирование утверждений",List.of(),
                List.of(new SectionEdit("novelty",text,confirmed,List.of(KEY),claims)),p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));
    }
    private static Section section(Project p) { return p.sections().stream().filter(s->s.id().equals("novelty")).findFirst().orElseThrow(); }
    private Project confirmed() { return confirm(fixture()); }
    private Project confirm(Project p) {
        return projects.save(p.defenseId(),new Edit(p.version(),"Секретарь","Проверена цитата",List.of(new FactEdit(KEY,TEXT,true)),List.of(),p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));
    }
    private Project fixture() { return fixture(true); }
    private Project fixture(boolean validPage) {
        var d=defenses.create(new CreateDefenseCommand("test","Проверка утверждений",Degree.CANDIDATE,LocalDate.of(2027,1,1)));
        var docs=new ArrayList<Document>();
        for(int i=1;i<=2;i++) {
            String value=i==1?TEXT:"Непроверенное утверждение на 99 процентов.";
            var field=new Field("FOUND",List.of(new Evidence(value,7,value,0,value.length(),"PDF_TEXT")));
            docs.add(new Document("doc-"+i,"abstract-"+i+".pdf","sha-"+i,"ABSTRACT","READ",false,List.of(),Map.of("novelty",field),List.of(new PageText(7,validPage?value:"На странице другой текст.",null,"PDF_TEXT")),List.of()));
        }
        var s=archive.append(d.id(),new Card("REVIEW",docs,Map.of(),Map.of()),List.of());
        return projects.generate(s.defenseId(),s.id(),0,"Секретарь","Начало");
    }
}
