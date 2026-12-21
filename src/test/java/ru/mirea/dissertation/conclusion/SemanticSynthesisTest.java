package ru.mirea.dissertation.conclusion;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.conclusion.application.api.*;
import ru.mirea.dissertation.conclusion.application.api.ConclusionProjects.*;
import ru.mirea.dissertation.conclusion.application.api.SectionSynthesis.*;
import ru.mirea.dissertation.conclusion.application.port.TextSynthesis;
import ru.mirea.dissertation.defense.application.api.*;
import ru.mirea.dissertation.documents.application.api.*;
import ru.mirea.dissertation.documents.application.api.ExtractDocuments.*;
import ru.mirea.dissertation.documents.application.port.ExtractionArchive;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("dev")
class SemanticSynthesisTest {
    private static final String KEY="document.doc-1.novelty";
    private static final String QUOTE="Предложен радиофотонный метод формирования помехового сигнала. Время формирования составляет 1 мкс.";
    private static final String TEXT="Радиофотонный метод позволяет сформировать помеховый сигнал за 1 мкс.";
    @Autowired ConclusionProjects projects; @Autowired SectionSynthesis synthesis;
    @Autowired CreateDefenseUseCase defenses; @Autowired ExtractionArchive archive;
    @MockitoBean TextSynthesis model;
    @BeforeEach void model() {
        when(model.status()).thenReturn(new ModelStatus(true,"local-test","a".repeat(64),"Доступна"));
        when(model.generate(any())).thenReturn(generated(TEXT,QUOTE));
        when(model.verify(any(),any())).thenReturn(List.of(new Verification(1,"SUPPORTED","Утверждение следует из цитаты")));
    }
    @Test void queuesIdempotentlyAndDoesNotChangeProjectUntilExplicitApplication() {
        var p=fixture(true);UUID key=UUID.randomUUID();var j=start(p,key);
        assertThat(start(p,key)).isEqualTo(j);
        assertThatThrownBy(()->synthesis.enqueue(p.defenseId(),key,"novelty",p.version(),"Другой автор","Генерация")).isInstanceOf(IllegalStateException.class);
        synthesis.runNext();var detail=synthesis.find(p.defenseId(),j.id());
        assertThat(detail.job().state()).isEqualTo("READY");assertThat(detail.draft().issues()).isEmpty();
        assertThat(projects.current(p.defenseId())).isEqualTo(p);
        var applied=synthesis.apply(p.defenseId(),j.id(),"Редактор","Применён черновик",false);
        assertThat(synthesis.apply(p.defenseId(),j.id(),"Редактор","Повтор запроса",false)).isEqualTo(applied);
        var claim=section(applied).claims().getFirst();assertThat(claim.origin()).isEqualTo("MODEL_SYNTHESIS");assertThat(claim.confirmed()).isFalse();
        assertThat(claim.generatorVersion()).contains(j.id().toString(),"local-test", "a".repeat(64));assertThat(claim.bases().getFirst().sources().getFirst().quote()).isEqualTo(QUOTE);
        assertThat(projects.history(p.defenseId())).hasSize(p.version()+1);
    }
    @Test void leavesUnconfirmedSourcePreviewSeparateFromTheProject() {
        var p=fixture(false);var j=start(p,UUID.randomUUID());synthesis.runNext();
        var result=synthesis.find(p.defenseId(),j.id());assertThat(result.job().state()).isEqualTo("NEEDS_SOURCES");
        assertThat(result.draft().issues()).anyMatch(i->i.code().equals("SOURCE_UNCONFIRMED"));
        assertThatThrownBy(()->synthesis.apply(p.defenseId(),j.id(),"Редактор","Применить",false)).isInstanceOf(IllegalStateException.class);
        assertThat(projects.current(p.defenseId())).isEqualTo(p);
    }
    @Test void exportsMarkedPreviewWithExactEvidenceWithoutApplyingOrConfirmingIt() throws Exception {
        var p=fixture(false);var j=start(p,UUID.randomUUID());synthesis.runNext();
        var xml=docxText(synthesis.previewDocx(p.defenseId(),p.version()));
        assertThat(xml).contains("Предварительный текст с результатами генерации",TEXT,QUOTE,j.id().toString());
        assertThat(projects.current(p.defenseId())).isEqualTo(p);
        assertThat(projects.current(p.defenseId()).facts()).noneMatch(Fact::confirmed);
        assertThat(synthesis.find(p.defenseId(),j.id()).job().state()).isEqualTo("NEEDS_SOURCES");
        assertThatThrownBy(()->synthesis.previewDocx(p.defenseId(),p.version()+1)).isInstanceOf(ProjectConflict.class);
    }
    @Test void refusesPreviewAfterSourceCardChanged() {
        var p=fixture(false);start(p,UUID.randomUUID());synthesis.runNext();
        correctionsFor(p);
        assertThatThrownBy(()->synthesis.previewDocx(p.defenseId(),p.version())).isInstanceOf(ProjectConflict.class);
    }
    @Test void exportsValidSectionsAndDisclosesRejectedSectionsWithoutChangingSavedText() throws Exception {
        var p=fixture(false);start(p,UUID.randomUUID());synthesis.runNext();
        when(model.generate(any())).thenReturn(generated("Время составляет 99 мкс.",QUOTE));
        var rejected=synthesis.enqueue(p.defenseId(),UUID.randomUUID(),"reliability",p.version(),"Автор","Проверка отклонённого раздела");
        synthesis.runNext();assertThat(synthesis.find(p.defenseId(),rejected.id()).job().state()).isEqualTo("REJECTED");
        var xml=docxText(synthesis.previewDocx(p.defenseId(),p.version()));
        assertThat(xml).contains(TEXT,"Не включены черновики разделов: Достоверность результатов", "Черновик раздела не прошёл проверки").doesNotContain("99 мкс");
        assertThat(projects.current(p.defenseId())).isEqualTo(p);
    }
    @Autowired CardCorrections corrections;
    private CardCorrections.Result correctionsFor(Project p) {
        return corrections.save(p.defenseId(),p.snapshotId(),0,List.of(new CardCorrections.Change("identity.title","SET","Изменение источника")),"Изменено основание");
    }
    private static String docxText(byte[] data) throws Exception {
        var text=new StringBuilder();
        try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data))){
            for(var e=zip.getNextEntry();e!=null;e=zip.getNextEntry())if(e.getName().endsWith(".xml"))text.append(new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
        }return text.toString();
    }
    @Test void rejectsInventedNumberUnknownSourceAndQuotesInsteadOfWritingThem() {
        var p=fixture(true);when(model.generate(any())).thenReturn(generated("Сигнал формируется за 99 мкс.",QUOTE));
        var j=start(p,UUID.randomUUID());synthesis.runNext();
        assertThat(synthesis.find(p.defenseId(),j.id()).draft().issues()).anyMatch(i->i.code().equals("UNSUPPORTED_NUMBER"));
        assertThat(synthesis.find(p.defenseId(),j.id()).job().state()).isEqualTo("REJECTED");verify(model,never()).verify(any(),any());
        when(model.generate(any())).thenReturn(new TextSynthesis.Generated(List.of(new SynthesizedClaim(TEXT,List.of(new Citation("unknown",QUOTE)))),List.of(),"local-test","a".repeat(64),"test-1"));
        j=start(p,UUID.randomUUID());synthesis.runNext();assertThat(synthesis.find(p.defenseId(),j.id()).draft().issues()).anyMatch(i->i.code().equals("UNKNOWN_SOURCE"));
        when(model.generate(any())).thenReturn(generated(TEXT,"Это выдуманная цитата из документа."));
        j=start(p,UUID.randomUUID());synthesis.runNext();assertThat(synthesis.find(p.defenseId(),j.id()).draft().issues()).anyMatch(i->i.code().equals("QUOTE_MISMATCH"));
        assertThat(projects.current(p.defenseId())).isEqualTo(p);
    }
    @Test void rejectsCouncilDecisionAndUnsupportedName() {
        var p=fixture(true);when(model.generate(any())).thenReturn(generated("Совет решил присудить учёную степень.",QUOTE));
        var j=start(p,UUID.randomUUID());synthesis.runNext();assertThat(synthesis.find(p.defenseId(),j.id()).draft().issues()).anyMatch(i->i.code().equals("COUNCIL_DECISION"));
        when(model.generate(any())).thenReturn(generated("Метод предложил Иванов И.И.",QUOTE));
        j=start(p,UUID.randomUUID());synthesis.runNext();assertThat(synthesis.find(p.defenseId(),j.id()).draft().issues()).anyMatch(i->i.code().equals("UNSUPPORTED_NAME"));
    }
    @Test void semanticUncertaintyPreventsApplication() {
        var p=fixture(true);when(model.verify(any(),any())).thenReturn(List.of(new Verification(1,"UNCERTAIN","Не подтверждена причинная связь")));
        var j=start(p,UUID.randomUUID());synthesis.runNext();var result=synthesis.find(p.defenseId(),j.id());
        assertThat(result.job().state()).isEqualTo("REJECTED");assertThat(result.draft().issues()).anyMatch(i->i.code().equals("SEMANTIC_UNCERTAIN"));
        assertThatThrownBy(()->synthesis.apply(p.defenseId(),j.id(),"Редактор","Применить",true)).isInstanceOf(IllegalStateException.class);
    }
    @Test void changingProjectWhileModelRunsMakesTheResultStale() {
        var p=fixture(true);
        when(model.generate(any())).thenAnswer(invocation->{projects.save(p.defenseId(),new Edit(p.version(),"Редактор","Параллельная правка",List.of(new FactEdit("identity.applicant","Новое имя",false)),List.of(),p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));return generated(TEXT,QUOTE);});
        var j=start(p,UUID.randomUUID());synthesis.runNext();assertThat(synthesis.find(p.defenseId(),j.id()).job().state()).isEqualTo("STALE");
        assertThat(section(projects.current(p.defenseId())).text()).isEqualTo(section(p).text());
    }
    @Test void protectsManualTextAndPreservesModelOriginForConfirmedExcerpt() {
        var p=fixture(true);p=projects.save(p.defenseId(),new Edit(p.version(),"Редактор","Ручной текст",List.of(),List.of(new SectionEdit("novelty","Ручной абзац",false,List.of(KEY))),p.publications(),p.specialtyMappings(),p.policy(),p.meeting()));
        when(model.generate(any())).thenReturn(generated("Время формирования сигнала составляет 1 мкс.","Время формирования составляет 1 мкс."));
        var j=start(p,UUID.randomUUID());synthesis.runNext();UUID defense=p.defenseId();
        assertThatThrownBy(()->synthesis.apply(defense,j.id(),"Редактор","Применить",false)).isInstanceOf(IllegalStateException.class);
        var applied=synthesis.apply(defense,j.id(),"Редактор","Подтверждённая замена",true);var s=section(applied);var c=s.claims().getFirst();
        var reviewed=projects.save(defense,new Edit(applied.version(),"Проверяющий","Проверен смысл",List.of(),
                List.of(new SectionEdit("novelty",s.text(),true,s.bases(),List.of(new ClaimEdit(c.id(),c.text(),true,List.of(KEY))))),applied.publications(),applied.specialtyMappings(),applied.policy(),applied.meeting()));
        assertThat(section(reviewed).confirmed()).isTrue();assertThat(section(reviewed).claims().getFirst().origin()).isEqualTo("MODEL_SYNTHESIS");
        assertThat(projects.checks(defense)).noneMatch(f->f.code().equals("CLAIM_STALE_BASIS")&&f.fields().contains("section.novelty"));
        assertThat(projects.version(defense,p.version())).isEqualTo(p);
    }
    @Test void retryRecoversProviderFailureAndKeepsRequestInputs() {
        var p=fixture(true);when(model.generate(any())).thenThrow(new SynthesisFailure("MODEL_UNAVAILABLE","Нет связи"));
        var j=start(p,UUID.randomUUID());synthesis.runNext();assertThat(synthesis.find(p.defenseId(),j.id()).job().state()).isEqualTo("FAILED");
        doReturn(generated(TEXT,QUOTE)).when(model).generate(any());synthesis.retry(p.defenseId(),j.id());synthesis.runNext();
        var retried=synthesis.find(p.defenseId(),j.id());assertThat(retried.job().attempts()).isEqualTo(2);assertThat(retried.job().state()).isEqualTo("READY");
    }
    private Job start(Project p,UUID key) { return synthesis.enqueue(p.defenseId(),key,"novelty",p.version(),"Автор запуска","Генерация"); }
    private static TextSynthesis.Generated generated(String text,String quote) { return new TextSynthesis.Generated(List.of(new SynthesizedClaim(text,List.of(new Citation("e1",quote)))),List.of(),"local-test","a".repeat(64),"test-prompt-1"); }
    private static Section section(Project p) { return p.sections().stream().filter(s->s.id().equals("novelty")).findFirst().orElseThrow(); }
    private Project fixture(boolean confirm) {
        var defense=defenses.create(new CreateDefenseCommand("test","Тест генерации",Degree.CANDIDATE,LocalDate.of(2027,1,1)));
        var field=new Field("FOUND",List.of(new Evidence(QUOTE,2,QUOTE,0,QUOTE.length(),"PDF_TEXT")));
        var doc=new Document("doc-1","abstract.pdf","sha-test","ABSTRACT","READ",false,List.of(),Map.of("novelty",field,"reliability",field),List.of(new PageText(2,QUOTE,null,"PDF_TEXT")),List.of());
        var snapshot=archive.append(defense.id(),new Card("REVIEW",List.of(doc),Map.of(),Map.of()),List.of());
        var p=projects.generate(defense.id(),snapshot.id(),0,"Автор","Начало");
        return confirm?projects.save(p.defenseId(),new Edit(p.version(),"Проверяющий","Сверена цитата",List.of(new FactEdit(KEY,QUOTE,true)),List.of(),p.publications(),p.specialtyMappings(),p.policy(),p.meeting())):p;
    }
}
